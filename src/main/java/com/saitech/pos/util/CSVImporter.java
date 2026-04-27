package com.saitech.pos.util;

import com.saitech.pos.dao.HsnMasterDAO;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.FileReader;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

public class CSVImporter {
    private static final Logger logger = LoggerFactory.getLogger(CSVImporter.class);

    public boolean importMedicines(String filePath, Map<String, String> columnMapping, Consumer<Integer> progressCallback) {
        String sql = "INSERT INTO medicine_master (brand_name, generic_name, hsn_code, category_name, manufacturer_name, drug_schedule, " +
                "pack_size_label, unit_name, unit_symbol, mrp, ratio, net_content) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT (brand_name) DO UPDATE SET " +
                "generic_name = COALESCE(EXCLUDED.generic_name, medicine_master.generic_name), " +
                "hsn_code = COALESCE(EXCLUDED.hsn_code, medicine_master.hsn_code), " +
                "category_name = COALESCE(EXCLUDED.category_name, medicine_master.category_name), " +
                "manufacturer_name = COALESCE(EXCLUDED.manufacturer_name, medicine_master.manufacturer_name), " +
                "drug_schedule = COALESCE(EXCLUDED.drug_schedule, medicine_master.drug_schedule), " +
                "pack_size_label = COALESCE(EXCLUDED.pack_size_label, medicine_master.pack_size_label), " +
                "unit_name = COALESCE(EXCLUDED.unit_name, medicine_master.unit_name), " +
                "unit_symbol = COALESCE(EXCLUDED.unit_symbol, medicine_master.unit_symbol), " +
                "mrp = COALESCE(EXCLUDED.mrp, medicine_master.mrp), " +
                "ratio = COALESCE(EXCLUDED.ratio, medicine_master.ratio), " +
                "net_content = COALESCE(EXCLUDED.net_content, medicine_master.net_content)";

        try (Connection conn = DatabaseUtil.getConnection()) {
            DataPortabilityUtil.ensureMedicineMasterTableExists(conn);
            try (BufferedReader reader = new BufferedReader(new FileReader(filePath));
                 PreparedStatement ps = conn.prepareStatement(sql)) {
            
            conn.setAutoCommit(false);
            String line;
            int count = 0;
            Set<String> seenBrands = new HashSet<>();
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
                String packSizeLabel = getValue(parts, columnMapping.get("pack_size_label"));
                String unitName = getValue(parts, columnMapping.get("unit_name"));
                String unitSymbol = getValue(parts, columnMapping.get("unit_symbol"));
                String mrp = getValue(parts, columnMapping.get("mrp"));
                String ratio = getValue(parts, columnMapping.get("ratio"));
                String netContent = getValue(parts, columnMapping.get("net_content"));

                if (brand == null || brand.isEmpty()) continue;
                String normalizedBrand = truncate(brand.toUpperCase(), 255);
                if (!seenBrands.add(normalizedBrand)) {
                    continue;
                }
                String normalizedGeneric = generic.length() > 0 ? generic.toString().toUpperCase() : null;
                String normalizedPackSize = packSizeLabel != null ? truncate(packSizeLabel.toUpperCase(), 100) : null;
                String normalizedNetContent = netContent != null ? truncate(netContent.toUpperCase(), 100) : null;
                String normalizedCategory = category != null ? truncate(category.toUpperCase(), 100) : null;
                String normalizedManufacturer = manufacturer != null ? truncate(manufacturer.toUpperCase(), 255) : null;

                if (hsn.length() < 8) {
                    hsn = MedicineHsnAutoFillUtil.suggestHsn(
                            hsn,
                            normalizedCategory,
                            normalizedGeneric,
                            normalizedBrand);
                }

                MedicineAutoFillUtil.UnitSuggestion unitSuggestion = MedicineAutoFillUtil.suggestUnit(
                        unitName != null ? unitName.toUpperCase() : null,
                        unitSymbol != null ? unitSymbol.toUpperCase() : null,
                        normalizedPackSize,
                        normalizedBrand,
                        normalizedGeneric,
                        normalizedNetContent);
                java.math.BigDecimal parsedRatio = parseBigDecimal(ratio);
                if (parsedRatio == null) {
                    parsedRatio = MedicineAutoFillUtil.suggestRatio(normalizedPackSize, unitSuggestion);
                }
                if (normalizedNetContent == null) {
                    normalizedNetContent = MedicineAutoFillUtil.chooseNetContent(null, normalizedPackSize);
                }
                String normalizedUnitName = unitName != null ? truncate(unitName.toUpperCase(), 50)
                        : (unitSuggestion != null ? truncate(unitSuggestion.unitName(), 50) : null);
                String normalizedUnitSymbol = unitSymbol != null ? truncate(unitSymbol.toUpperCase(), 10)
                        : (unitSuggestion != null ? truncate(unitSuggestion.unitSymbol(), 10) : null);

                ps.setString(1, normalizedBrand);
                ps.setString(2, normalizedGeneric);
                ps.setString(3, hsn.isEmpty() ? null : hsn);
                ps.setString(4, normalizedCategory);
                ps.setString(5, normalizedManufacturer);
                ps.setString(6, schedule);
                ps.setString(7, normalizedPackSize);
                ps.setString(8, normalizedUnitName);
                ps.setString(9, normalizedUnitSymbol);
                ps.setBigDecimal(10, parseBigDecimal(mrp));
                ps.setBigDecimal(11, parsedRatio);
                ps.setString(12, normalizedNetContent);
                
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

    private java.math.BigDecimal parseBigDecimal(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return new java.math.BigDecimal(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
