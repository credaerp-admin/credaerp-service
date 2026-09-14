package com.saitech.pos.util;

import com.saitech.pos.dao.HsnMasterDAO;
import com.saitech.pos.dao.MedicineMasterDAO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Utility to export and import medicine reference data for client bootstrap.
 */
public final class DataPortabilityUtil {
    private static final Logger logger = LoggerFactory.getLogger(DataPortabilityUtil.class);
    private static final String DEFAULT_EXPORT_FILE = "medicine_data_export.csv";

    /**
     * Canonical category name mapping — normalizes aliases from cloud/external
     * medicine databases to the official category names seeded in the system.
     * Key: upper-case alias; Value: canonical system category name.
     */
    private static final java.util.Map<String, String> CATEGORY_CANONICAL = java.util.Map.ofEntries(
        java.util.Map.entry("ALLOPATHY",            "Allopathic"),
        java.util.Map.entry("ALLOPATHIC",           "Allopathic"),
        java.util.Map.entry("ALLOPATHIC MEDICINE",  "Allopathic"),
        java.util.Map.entry("AYURVEDA",             "Ayurvedic"),
        java.util.Map.entry("AYURVEDIC",            "Ayurvedic"),
        java.util.Map.entry("AYURVEDIC MEDICINE",   "Ayurvedic"),
        java.util.Map.entry("UNANI",                "Ayurvedic"),
        java.util.Map.entry("HOMEOPATHY",           "Ayurvedic"),
        java.util.Map.entry("FMCG",                 "FMCG / Cosmetics"),
        java.util.Map.entry("COSMETICS",            "FMCG / Cosmetics"),
        java.util.Map.entry("FMCG/COSMETICS",       "FMCG / Cosmetics"),
        java.util.Map.entry("OTC",                  "FMCG / Cosmetics"),
        java.util.Map.entry("SURGICAL",             "Surgicals & Disposables"),
        java.util.Map.entry("SURGICALS",            "Surgicals & Disposables"),
        java.util.Map.entry("SURGICAL & DISPOSABLES","Surgicals & Disposables"),
        java.util.Map.entry("VETERINARY",           "Veterinary"),
        java.util.Map.entry("VETERINARY MEDICINE",  "Veterinary")
    );

    /** Normalizes a raw category name from external source to the canonical system name. */
    private static String normalizeCategoryName(String raw) {
        if (raw == null || raw.isBlank()) return raw;
        String upper = raw.trim().toUpperCase();
        return CATEGORY_CANONICAL.getOrDefault(upper, raw.trim());
    }


    private DataPortabilityUtil() {
    }

    public static void main(String[] args) {
        if (args.length < 1) {
            System.out.println("Usage: java DataPortabilityUtil <export|import> [file_path]");
            return;
        }

        String action = args[0].toLowerCase();
        String filePath = args.length > 1 ? args[1] : DEFAULT_EXPORT_FILE;

        try {
            TenantContext.bindConfiguredTenant();
            DatabaseInitializer.initialize();
            TenantContext.runWithTenant(Constants.APP_TENANT_ID, () -> {
                try {
                    if ("export".equals(action)) {
                        exportData(filePath);
                    } else if ("import".equals(action)) {
                        importData(filePath);
                    } else {
                        System.out.println("Invalid action. Use 'export' or 'import'.");
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } catch (Exception e) {
            logger.error("Data portability operation failed for action {}", action, e);
            System.err.println("Operation failed: " + e.getMessage());
            System.exit(1);
        } finally {
            DatabaseUtil.closePool();
        }
    }

    public static void exportData(String filePath) throws SQLException, IOException {
        System.out.println("Exporting medicine_master to " + filePath + "...");
        String sql = "SELECT brand_name, generic_name, hsn_code, category_name, manufacturer_name, drug_schedule, " +
                "pack_size_label, unit_name, unit_symbol, mrp, ratio, net_content " +
                "FROM medicine_master ORDER BY brand_name";

        int count = 0;
        try (Connection conn = DatabaseUtil.getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(sql);
             PrintWriter writer = new PrintWriter(new BufferedWriter(new FileWriter(filePath)))) {
            writer.println("brand_name,generic_name,hsn_code,category_name,manufacturer_name,drug_schedule,pack_size_label,unit_name,unit_symbol,mrp,ratio,net_content");

            while (rs.next()) {
                StringBuilder sb = new StringBuilder();
                sb.append(escapeCsv(rs.getString("brand_name"))).append(",");
                sb.append(escapeCsv(rs.getString("generic_name"))).append(",");
                sb.append(escapeCsv(rs.getString("hsn_code"))).append(",");
                sb.append(escapeCsv(rs.getString("category_name"))).append(",");
                sb.append(escapeCsv(rs.getString("manufacturer_name"))).append(",");
                sb.append(escapeCsv(rs.getString("drug_schedule"))).append(",");
                sb.append(escapeCsv(rs.getString("pack_size_label"))).append(",");
                sb.append(escapeCsv(rs.getString("unit_name"))).append(",");
                sb.append(escapeCsv(rs.getString("unit_symbol"))).append(",");
                sb.append(escapeCsv(rs.getString("mrp"))).append(",");
                sb.append(escapeCsv(rs.getString("ratio"))).append(",");
                sb.append(escapeCsv(rs.getString("net_content")));
                writer.println(sb);
                count++;
                if (count % 10000 == 0) {
                    System.out.println("Exported " + count + " records...");
                }
            }
        }

        System.out.println("Export completed. Total records: " + count);
    }

    public static void importData(String filePath) throws SQLException, IOException {
        System.out.println("Importing medicine_master from " + filePath + "...");
        int tenantId = TenantContext.getCurrentTenantId();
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

        int count = 0;
        try (Connection conn = DatabaseUtil.getConnection()) {
            ensureMedicineMasterTableExists(conn);
            boolean originalAutoCommit = conn.getAutoCommit();
            try {
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement(sql);
                     BufferedReader reader = new BufferedReader(new FileReader(filePath))) {
                    reader.readLine(); // Skip header
                    String line;
                    while ((line = reader.readLine()) != null) {
                        String[] fields = parseCsvLine(line);
                        if (fields.length < 6) {
                            continue;
                        }
                        String brandName = normalize(readField(fields, 0));
                        String genericName = normalize(readField(fields, 1));
                        String importedHsn = HsnMasterDAO.normalizeHsnCode(readField(fields, 2));
                        String categoryName = normalizeCategoryName(normalize(readField(fields, 3)));
                        String manufacturerName = normalize(readField(fields, 4));
                        if (importedHsn.length() < 8) {
                            importedHsn = MedicineHsnAutoFillUtil.suggestHsn(importedHsn, categoryName, genericName, brandName);
                        }
                        ps.setString(1, brandName);
                        ps.setString(2, genericName);
                        ps.setString(3, importedHsn.isBlank() ? null : importedHsn);
                        ps.setString(4, categoryName);
                        ps.setString(5, manufacturerName);
                        ps.setString(6, normalize(readField(fields, 5)));
                        ps.setString(7, normalize(readField(fields, 6)));
                        ps.setString(8, normalize(readField(fields, 7)));
                        ps.setString(9, normalize(readField(fields, 8)));
                        ps.setBigDecimal(10, parseBigDecimal(readField(fields, 9)));
                        ps.setBigDecimal(11, parseBigDecimal(readField(fields, 10)));
                        ps.setString(12, normalize(readField(fields, 11)));
                        ps.addBatch();
                        count++;

                        if (count % 1000 == 0) {
                            ps.executeBatch();
                            if (count % 10000 == 0) {
                                System.out.println("Imported " + count + " records...");
                            }
                        }
                    }
                    ps.executeBatch();
                }
                autoPopulateMasterTables(conn, tenantId);
                conn.commit();
            } catch (SQLException | IOException e) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackException) {
                    logger.error("Rollback failed after import error", rollbackException);
                }
                throw e;
            } finally {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                } catch (SQLException autoCommitEx) {
                    logger.error("Failed to restore auto-commit", autoCommitEx);
                }
            }
        }

        System.out.println("Import completed. Total records processed: " + count);
    }

    private static void autoPopulateMasterTables(Connection conn, int tenantId) throws SQLException {
        System.out.println("Auto-populating master tables from imported data...");

        int categoryCount = insertDistinctCategory(conn, tenantId);
        System.out.println("Added " + categoryCount + " unique categories.");

        int manufacturerCount = insertDistinctManufacturer(conn, tenantId);
        System.out.println("Added " + manufacturerCount + " unique manufacturers.");

        System.out.println("Adding unique drug schedules...");
        int scheduleCount = insertDistinctSchedule(conn, tenantId);
        System.out.println("Added " + scheduleCount + " unique drug schedules.");

        int unitCount = insertDistinctUnits(conn, tenantId);
        System.out.println("Added " + unitCount + " unique units.");

        System.out.println("Adding unique generic salt names (this may take a moment)...");
        int genericCount = insertDistinctGenericContent(conn, tenantId);
        System.out.println("Added " + genericCount + " unique generic salt names.");

        System.out.println("Master tables auto-population complete! Ready for use.");
    }

    private static int insertDistinctCategory(Connection conn, int tenantId) throws SQLException {
        // Insert only categories that do NOT already exist (case-insensitive check).
        // We use TRIM(mm.category_name) as-is (not UPPER) because the cloud sync
        // normalizes it first via normalizeCategoryName(); ILIKE ensures we don't
        // create "ALLOPATHIC" when "Allopathic" is already seeded.
        String sql = "INSERT INTO category (name, description, tenant_id) " +
                "SELECT DISTINCT TRIM(mm.category_name), 'Auto-imported from Reference', ? " +
                "FROM medicine_master mm " +
                "WHERE mm.category_name IS NOT NULL AND TRIM(mm.category_name) <> '' " +
                "AND NOT EXISTS (" +
                "  SELECT 1 FROM category c " +
                "  WHERE c.tenant_id = ? AND c.name ILIKE TRIM(mm.category_name)" +
                ")";
        return executeDistinctInsert(conn, sql, tenantId);
    }


    private static int insertDistinctManufacturer(Connection conn, int tenantId) throws SQLException {
        String sql = "INSERT INTO manufacturer (name, description, tenant_id) " +
                "SELECT DISTINCT UPPER(TRIM(mm.manufacturer_name)), 'Auto-imported from Reference', ? " +
                "FROM medicine_master mm " +
                "WHERE mm.manufacturer_name IS NOT NULL AND TRIM(mm.manufacturer_name) <> '' " +
                "AND NOT EXISTS (" +
                "  SELECT 1 FROM manufacturer m " +
                "  WHERE m.tenant_id = ? AND m.name = UPPER(TRIM(mm.manufacturer_name))" +
                ")";
        return executeDistinctInsert(conn, sql, tenantId);
    }

    private static int insertDistinctSchedule(Connection conn, int tenantId) throws SQLException {
        String sql = "INSERT INTO drug_schedule (name, description, warning_message, tenant_id) " +
                "SELECT DISTINCT UPPER(TRIM(mm.drug_schedule)), 'Auto-imported from Reference', 'Auto-imported schedule reference', ? " +
                "FROM medicine_master mm " +
                "WHERE mm.drug_schedule IS NOT NULL AND TRIM(mm.drug_schedule) <> '' " +
                "AND NOT EXISTS (" +
                "  SELECT 1 FROM drug_schedule ds " +
                "  WHERE ds.tenant_id = ? AND ds.name = UPPER(TRIM(mm.drug_schedule))" +
                ")";
        return executeDistinctInsert(conn, sql, tenantId);
    }

    private static int insertDistinctGenericContent(Connection conn, int tenantId) throws SQLException {
        String sql = "INSERT INTO generic_content (name, description, tenant_id) " +
                "SELECT DISTINCT UPPER(TRIM(mm.generic_name)), 'Auto-imported from Reference', ? " +
                "FROM medicine_master mm " +
                "WHERE mm.generic_name IS NOT NULL AND TRIM(mm.generic_name) <> '' " +
                "AND NOT EXISTS (" +
                "  SELECT 1 FROM generic_content gc " +
                "  WHERE gc.tenant_id = ? AND gc.name = UPPER(TRIM(mm.generic_name))" +
                ")";
        return executeDistinctInsert(conn, sql, tenantId);
    }

    private static int executeDistinctInsert(Connection conn, String sql, int tenantId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
            return ps.executeUpdate();
        }
    }

    private static int insertDistinctUnits(Connection conn, int tenantId) throws SQLException {
        String sql = "INSERT INTO unit (unit_code, name, symbol, description, is_loose_unit, is_packing_unit, tenant_id) " +
                "SELECT DISTINCT " +
                "UPPER(TRIM(COALESCE(NULLIF(mm.unit_symbol, ''), NULLIF(mm.unit_name, '')))), " +
                "UPPER(TRIM(COALESCE(NULLIF(mm.unit_name, ''), NULLIF(mm.unit_symbol, '')))), " +
                "UPPER(TRIM(NULLIF(mm.unit_symbol, ''))), " +
                "'Auto-imported from Reference', true, false, ? " +
                "FROM medicine_master mm " +
                "WHERE COALESCE(NULLIF(TRIM(mm.unit_name), ''), NULLIF(TRIM(mm.unit_symbol), '')) IS NOT NULL " +
                "AND NOT EXISTS (" +
                "  SELECT 1 FROM unit u " +
                "  WHERE u.tenant_id = ? " +
                "    AND (" +
                "      UPPER(COALESCE(u.unit_code, '')) = UPPER(TRIM(COALESCE(NULLIF(mm.unit_symbol, ''), NULLIF(mm.unit_name, '')))) " +
                "      OR UPPER(COALESCE(u.name, '')) = UPPER(TRIM(COALESCE(NULLIF(mm.unit_name, ''), NULLIF(mm.unit_symbol, ''))))" +
                "    )" +
                ")";
        return executeDistinctInsert(conn, sql, tenantId);
    }

    public static void ensureMedicineMasterTableExists(Connection conn) throws SQLException {
        new MedicineMasterDAO().initializeMasterData();
    }

    private static String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private static String normalize(String value) {
        return value == null ? null : value.trim();
    }

    private static String readField(String[] fields, int index) {
        if (index < 0 || index >= fields.length) {
            return null;
        }
        return fields[index];
    }

    private static java.math.BigDecimal parseBigDecimal(String value) {
        String normalized = normalize(value);
        if (normalized == null || normalized.isEmpty()) {
            return null;
        }
        try {
            return new java.math.BigDecimal(normalized);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String[] parseCsvLine(String line) {
        List<String> result = new ArrayList<>();
        boolean inQuotes = false;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    sb.append('"');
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
