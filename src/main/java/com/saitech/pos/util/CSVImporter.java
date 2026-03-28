package com.saitech.pos.util;

import com.saitech.pos.dao.HsnMasterDAO;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.FileReader;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Map;
import java.util.function.Consumer;

public class CSVImporter {
    private static final Logger logger = LoggerFactory.getLogger(CSVImporter.class);

    public boolean importMedicines(String filePath, Map<String, String> columnMapping, Consumer<Integer> progressCallback) {
        String sql = "INSERT INTO medicine_master (brand_name, generic_name, hsn_code, category_name, manufacturer_name, drug_schedule) " +
                "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (brand_name) DO NOTHING";

        try (Connection conn = DatabaseUtil.getConnection()) {
            DataPortabilityUtil.ensureMedicineMasterTableExists(conn);
            try (BufferedReader reader = new BufferedReader(new FileReader(filePath));
                 PreparedStatement ps = conn.prepareStatement(sql)) {
            
            conn.setAutoCommit(false);
            String line;
            int count = 0;
            int batchSize = 2500; // Increased batch size for 250k records
            
            // Skip header
            reader.readLine(); 
            
            while ((line = reader.readLine()) != null) {
                // Robust split that handles quotes
                String[] parts = line.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)"); 
                
                String brand = getValue(parts, columnMapping.get("brand_name"));
                String manufacturer = getValue(parts, columnMapping.get("manufacturer_name"));
                String category = getValue(parts, columnMapping.get("category_name"));
                
                // Join generic name components if multiple columns are specified (e.g., "7,8")
                String genericStr = columnMapping.get("generic_name");
                StringBuilder generic = new StringBuilder();
                if (genericStr != null) {
                    for (String idx : genericStr.split(",")) {
                        String val = getValue(parts, idx.trim());
                        if (val != null && !val.isEmpty()) {
                            if (generic.length() > 0) generic.append(" + ");
                            generic.append(val);
                        }
                    }
                }

                String hsn = HsnMasterDAO.normalizeHsnCode(getValue(parts, columnMapping.get("hsn_code")));
                String schedule = columnMapping.getOrDefault("drug_schedule", "H");

                if (brand == null || brand.isEmpty()) continue;

                ps.setString(1, truncate(brand.toUpperCase(), 255));
                ps.setString(2, generic.length() > 0 ? generic.toString().toUpperCase() : null);
                ps.setString(3, hsn.isEmpty() ? null : hsn);
                ps.setString(4, category != null ? truncate(category.toUpperCase(), 100) : null);
                ps.setString(5, manufacturer != null ? truncate(manufacturer.toUpperCase(), 255) : null);
                ps.setString(6, schedule);
                
                ps.addBatch();
                count++;

                if (count % batchSize == 0) {
                    ps.executeBatch();
                    if (progressCallback != null) progressCallback.accept(count); 
                }
            }
            
            ps.executeBatch();
            conn.commit();
            return true;
        }
        } catch (Exception e) {
            logger.error("Error importing CSV: {}", filePath, e);
            return false;
        }
    }

    private String getValue(String[] parts, String indexStr) {
        if (indexStr == null) return null;
        try {
            int idx = Integer.parseInt(indexStr);
            if (idx >= 0 && idx < parts.length) {
                String val = parts[idx].trim();
                if (val.startsWith("\"") && val.endsWith("\"")) {
                    val = val.substring(1, val.length() - 1);
                }
                return val;
            }
        } catch (NumberFormatException e) {
            // Might be a literal value if not an integer
            return indexStr;
        }
        return null;
    }

    private String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }
}
