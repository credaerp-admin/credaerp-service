package com.saitech.pos.util;

import java.io.*;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import com.saitech.pos.dao.MedicineMasterDAO;

/**
 * Utility to export and import Medicine Master data for easy client setup.
 */
public class DataPortabilityUtil {
    private static final String DEFAULT_EXPORT_FILE = "medicine_data_export.csv";


    public static void main(String[] args) {
        if (args.length < 1) {
            System.out.println("Usage: java DataPortabilityUtil <export|import> [file_path]");
            return;
        }

        String action = args[0].toLowerCase();
        String filePath = (args.length > 1) ? args[1] : DEFAULT_EXPORT_FILE;

        try {
            DatabaseInitializer.initialize();
            if (action.equals("export")) {
                exportData(filePath);
            } else if (action.equals("import")) {
                importData(filePath);
            } else {
                System.out.println("Invalid action. Use 'export' or 'import'.");
            }
        } catch (Exception e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    public static void exportData(String filePath) throws SQLException, IOException {
        System.out.println("Exporting medicine_master to " + filePath + "...");
        String sql = "SELECT brand_name, generic_name, hsn_code, category_name, manufacturer_name, drug_schedule FROM medicine_master";
        
        int count = 0;
        try (Connection conn = DatabaseUtil.getConnection()) {
            try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql);
             PrintWriter writer = new PrintWriter(new BufferedWriter(new FileWriter(filePath)))) {
            
            // Header
            writer.println("brand_name,generic_name,hsn_code,category_name,manufacturer_name,drug_schedule");
            
            while (rs.next()) {
                StringBuilder sb = new StringBuilder();
                sb.append(escapeCsv(rs.getString("brand_name"))).append(",");
                sb.append(escapeCsv(rs.getString("generic_name"))).append(",");
                sb.append(escapeCsv(rs.getString("hsn_code"))).append(",");
                sb.append(escapeCsv(rs.getString("category_name"))).append(",");
                sb.append(escapeCsv(rs.getString("manufacturer_name"))).append(",");
                sb.append(escapeCsv(rs.getString("drug_schedule")));
                writer.println(sb.toString());
                count++;
                if (count % 10000 == 0) System.out.println("Exported " + count + " records...");
            }
        }
        System.out.println("Export completed. Total records: " + count);
    }
}

    public static void importData(String filePath) throws SQLException, IOException {
        System.out.println("Importing medicine_master from " + filePath + "...");
        String sql = "INSERT INTO medicine_master (brand_name, generic_name, hsn_code, category_name, manufacturer_name, drug_schedule) " +
                     "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (brand_name) DO NOTHING";
        
        int count = 0;
        try (Connection conn = DatabaseUtil.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(sql);
             BufferedReader reader = new BufferedReader(new FileReader(filePath))) {
            
            reader.readLine(); // Skip header
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = parseCsvLine(line);
                if (fields.length >= 6) {
                    for (int i = 0; i < 6; i++) {
                        ps.setString(i + 1, fields[i]);
                    }
                    ps.addBatch();
                    count++;
                    
                    if (count % 1000 == 0) {
                        ps.executeBatch();
                        if (count % 10000 == 0) System.out.println("Imported " + count + " records...");
                    }
                }
            }
            ps.executeBatch(); // Final batch
            
            System.out.println("Import completed. Total records processed: " + count);
            
            // Auto-populate Master tables
            autoPopulateMasterTables(conn);
        }
    }
}

    private static void autoPopulateMasterTables(Connection conn) {
        System.out.println("Auto-populating Master tables from imported data...");
        try (Statement st = conn.createStatement()) {
            // 1. Categories
            int catCount = st.executeUpdate("INSERT INTO category (name) " +
                    "SELECT DISTINCT UPPER(category_name) FROM medicine_master " +
                    "WHERE category_name IS NOT NULL AND category_name != '' " +
                    "ON CONFLICT (name) DO NOTHING");
            System.out.println("Added " + catCount + " unique categories.");

            // 2. Manufacturers
            int mfrCount = st.executeUpdate("INSERT INTO manufacturer (name) " +
                    "SELECT DISTINCT UPPER(manufacturer_name) FROM medicine_master " +
                    "WHERE manufacturer_name IS NOT NULL AND manufacturer_name != '' " +
                    "ON CONFLICT (name) DO NOTHING");
            System.out.println("Added " + mfrCount + " unique manufacturers.");

            /* 3. Brands (from Trade/Brand Name) - Disabled as per user request
            System.out.println("Adding unique brands...");
            int brdCount = st.executeUpdate("INSERT INTO brand (name) " +
                    "SELECT DISTINCT UPPER(brand_name) FROM medicine_master " +
                    "WHERE brand_name IS NOT NULL AND brand_name != '' " +
                    "ON CONFLICT (name) DO NOTHING");
            System.out.println("Added " + brdCount + " unique brands.");
            */

            // 4. Drug Schedules
            System.out.println("Adding unique drug schedules...");
            int schCount = st.executeUpdate("INSERT INTO drug_schedule (name, description) " +
                    "SELECT DISTINCT UPPER(drug_schedule), 'Auto-imported from Reference' FROM medicine_master " +
                    "WHERE drug_schedule IS NOT NULL AND drug_schedule != '' " +
                    "ON CONFLICT (name) DO NOTHING");
            System.out.println("Added " + schCount + " unique drug schedules.");

            // 5. Generic Salt Content
            System.out.println("Adding unique generic salt names (this may take a moment)...");
            int genCount = st.executeUpdate("INSERT INTO generic_content (name) " +
                    "SELECT DISTINCT UPPER(generic_name) FROM medicine_master " +
                    "WHERE generic_name IS NOT NULL AND generic_name != '' " +
                    "ON CONFLICT (name) DO NOTHING");
            System.out.println("Added " + genCount + " unique generic salt names.");

            System.out.println("Master tables auto-population complete! Ready for use.");
            System.gc(); // Suggest cleanup after heavy memory operations

        } catch (SQLException e) {
            System.err.println("Warning: Failed to auto-populate master tables. " + e.getMessage());
        }
    }

    public static void ensureMedicineMasterTableExists(Connection conn) throws SQLException {
        new MedicineMasterDAO().initializeMasterData();
    }

    private static String escapeCsv(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private static String[] parseCsvLine(String line) {
        List<String> result = new ArrayList<>();
        boolean inQuotes = false;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '\"') {
                    sb.append('\"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == ',' && !inQuotes) {
                result.add(sb.toString());
                sb.setLength(0);
            } else {
                sb.append(c);
            }
        }
        result.add(sb.toString());
        return result.toArray(new String[0]);
    }
}
