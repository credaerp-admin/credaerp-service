package com.saitech.pos.dao;

import com.saitech.pos.model.MedicineMaster;
import com.saitech.pos.util.DatabaseUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.saitech.pos.util.MedicineAutoFillUtil;
import java.util.concurrent.atomic.AtomicBoolean;

public class MedicineMasterDAO {
    private static final Logger logger = LoggerFactory.getLogger(MedicineMasterDAO.class);
    private static final AtomicBoolean populationInProgress = new AtomicBoolean(false);
    private static final String RESOURCE_PATH = "/data/medicines.csv";
    private static final int IMPORT_BATCH_SIZE = 2500;

    public List<MedicineMaster> search(String query) {
        List<MedicineMaster> results = new ArrayList<>();
        String sql = "SELECT * FROM medicine_master WHERE brand_name ILIKE ? OR generic_name ILIKE ? LIMIT 50";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            String pattern = "%" + query + "%";
            ps.setString(1, pattern);
            ps.setString(2, pattern);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    MedicineMaster mm = new MedicineMaster();
                    Map<String, Integer> columns = resultSetColumns(rs);
                    mm.setId(rs.getInt("id"));
                    mm.setBrandName(rs.getString("brand_name"));
                    mm.setGenericName(rs.getString("generic_name"));
                    mm.setHsnCode(rs.getString("hsn_code"));
                    mm.setCategoryName(rs.getString("category_name"));
                    mm.setManufacturerName(rs.getString("manufacturer_name"));
                    mm.setDrugSchedule(rs.getString("drug_schedule"));
                    mm.setPackSizeLabel(getOptionalString(rs, columns, "pack_size_label"));
                    mm.setUnitName(getOptionalString(rs, columns, "unit_name"));
                    mm.setUnitSymbol(getOptionalString(rs, columns, "unit_symbol"));
                    mm.setMrp(getOptionalBigDecimal(rs, columns, "mrp"));
                    mm.setRatio(getOptionalBigDecimal(rs, columns, "ratio"));
                    mm.setNetContent(getOptionalString(rs, columns, "net_content"));
                    results.add(mm);
                }
            }
        } catch (SQLException e) {
            logger.error("Error searching medicine master with query: {}", query, e);
        }
        return results;
    }

    public void initializeMasterData() {
        try (Connection conn = DatabaseUtil.getConnection()) {
            ensureSchema(conn);
            if (isEmpty(conn)) {
                logger.info("Medicine master is empty. Starting initial population from resources...");
                populateDataFromResources(conn);
            }
            ensureIndexes(conn);
            logger.info("Medicine master schema and reference data are ready.");
        } catch (Exception e) {
            logger.error("Error initializing medicine master data", e);
        }
    }

    /**
     * Public entry point to import an external update file (e.g. from sync script).
     */
    public void importUpdateFile(java.io.File file) {
        if (file == null || !file.exists()) {
            logger.warn("Update file not found: {}", file != null ? file.getAbsolutePath() : "null");
            return;
        }
        logger.info("Importing external medicine update from: {}", file.getAbsolutePath());
        try (Connection conn = DatabaseUtil.getConnection();
             java.io.InputStream in = new java.io.FileInputStream(file)) {
            populateDataFromInputStream(conn, in, file.getName());
        } catch (Exception e) {
            logger.error("Failed to import external update file: {}", file.getAbsolutePath(), e);
        }
    }

    private void ensureSchema(Connection conn) throws SQLException {
        String schema = "CREATE TABLE IF NOT EXISTS medicine_master (" +
                "id SERIAL PRIMARY KEY, " +
                "brand_name VARCHAR(255) UNIQUE NOT NULL, " +
                "generic_name VARCHAR(500), " +
                "hsn_code VARCHAR(50), " +
                "category_name VARCHAR(100), " +
                "manufacturer_name VARCHAR(255), " +
                "drug_schedule VARCHAR(50), " +
                "pack_size_label VARCHAR(100), " +
                "unit_name VARCHAR(50), " +
                "unit_symbol VARCHAR(10), " +
                "mrp NUMERIC(10,2), " +
                "ratio NUMERIC(10,2), " +
                "net_content VARCHAR(100)" +
                ");";

        try (Statement st = conn.createStatement()) {
            st.execute(schema);
            st.execute("ALTER TABLE medicine_master ADD COLUMN IF NOT EXISTS pack_size_label VARCHAR(100)");
            st.execute("ALTER TABLE medicine_master ADD COLUMN IF NOT EXISTS unit_name VARCHAR(50)");
            st.execute("ALTER TABLE medicine_master ADD COLUMN IF NOT EXISTS unit_symbol VARCHAR(10)");
            st.execute("ALTER TABLE medicine_master ADD COLUMN IF NOT EXISTS mrp NUMERIC(10,2)");
            st.execute("ALTER TABLE medicine_master ADD COLUMN IF NOT EXISTS ratio NUMERIC(10,2)");
            st.execute("ALTER TABLE medicine_master ADD COLUMN IF NOT EXISTS net_content VARCHAR(100)");
        }
    }

    private void ensureIndexes(Connection conn) {
        try (Statement st = conn.createStatement()) {
            st.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm;");
            st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_brand_trgm ON medicine_master USING gin (brand_name gin_trgm_ops);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_generic_trgm ON medicine_master USING gin (generic_name gin_trgm_ops);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_cat_btree ON medicine_master (category_name);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_mfr_btree ON medicine_master (manufacturer_name);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_gen_btree ON medicine_master (generic_name);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_hsn_btree ON medicine_master (hsn_code);");
        } catch (SQLException e) {
            logger.warn("Medicine master index creation failed. Search may be slower on very large datasets.", e);
        }
    }

    private boolean isEmpty(Connection conn) throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM medicine_master")) {
            return rs.next() && rs.getInt(1) == 0;
        }
    }

    private void populateDataFromResources(Connection conn) {
        try (InputStream in = getClass().getResourceAsStream(RESOURCE_PATH)) {
            if (in == null) {
                logger.error("Could not find {} in classpath. Medicine master cannot be seeded automatically.", RESOURCE_PATH);
                return;
            }
            populateDataFromInputStream(conn, in, RESOURCE_PATH);
        } catch (Exception e) {
            logger.error("Failed to seed medicine master from {}", RESOURCE_PATH, e);
        }
    }

    private void populateDataFromInputStream(Connection conn, InputStream in, String sourceName) {
        if (!populationInProgress.compareAndSet(false, true)) {
            logger.info("Medicine master population is already in progress. Skipping duplicate request for {}.", sourceName);
            return;
        }

        String insertSql = "INSERT INTO medicine_master (brand_name, generic_name, hsn_code, category_name, manufacturer_name, drug_schedule, " +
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

        boolean originalAutoCommit = false;
        try {
            originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in));
                 PreparedStatement ps = conn.prepareStatement(insertSql)) {
                String headerLine = reader.readLine();
                if (headerLine == null) {
                    logger.warn("Medicine master seed file is empty.");
                    conn.commit();
                    return;
                }
                Map<String, Integer> headerIndexes = buildHeaderIndex(splitCsvLine(headerLine));
                java.util.Set<String> seenBrands = new java.util.HashSet<>();

                int imported = 0;
                int failed = 0;
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.trim().isEmpty()) {
                        continue;
                    }

                    try {
                        String[] parts = splitCsvLine(line);
                        String isDiscontinued = read(parts, resolveIndex(headerIndexes, "is_discontinued"));
                        if (isDiscontinued != null && isDiscontinued.equalsIgnoreCase("true")) {
                            continue;
                        }

                        String brandName = normalize(parts, resolveIndex(headerIndexes, "brand_name"), 255);
                        if (brandName == null || brandName.isBlank() || !seenBrands.add(brandName)) {
                            continue;
                        }

                        String comp1 = read(parts, resolveIndex(headerIndexes, "generic_name1"));
                        String comp2 = read(parts, resolveIndex(headerIndexes, "generic_name2"));
                        String genericNameStr = (comp1 == null ? "" : comp1.trim());
                        if (comp2 != null && !comp2.trim().isEmpty() && !comp2.trim().equalsIgnoreCase("null")) {
                            genericNameStr += " + " + comp2.trim();
                        }
                        String genericName = genericNameStr.length() > 500 ? genericNameStr.substring(0, 500) : genericNameStr;

                        String hsnCode = null; // Explicitly null as medicines.csv doesn't natively carry it
                        String categoryName = normalize(parts, resolveIndex(headerIndexes, "category_name"), 100);
                        String manufacturerName = normalize(parts, resolveIndex(headerIndexes, "manufacturer_name"), 255);
                        String drugSchedule = "H"; // Default
                        String packSizeLabel = normalize(parts, resolveIndex(headerIndexes, "pack_size_label"), 100);

                        // Agressively resolve missing unit characteristics upfront via Semantic Analysis
                        String netContent = MedicineAutoFillUtil.chooseNetContent(null, packSizeLabel);
                        MedicineAutoFillUtil.UnitSuggestion unitSuggestion = MedicineAutoFillUtil.suggestUnit(
                                null, null, packSizeLabel, brandName, genericName, netContent);
                        String unitName = unitSuggestion != null ? unitSuggestion.unitName() : null;
                        String unitSymbol = unitSuggestion != null ? unitSuggestion.unitSymbol() : null;
                        
                        BigDecimal ratio = MedicineAutoFillUtil.suggestRatio(packSizeLabel, unitSuggestion);
                        if (ratio == null || ratio.compareTo(BigDecimal.ZERO) <= 0) {
                            ratio = BigDecimal.ONE;
                        }
                        
                        String priceStr = read(parts, resolveIndex(headerIndexes, "mrp"));
                        if (priceStr != null) priceStr = priceStr.replace(",", "");
                        BigDecimal mrp = parseDecimal(priceStr);

                        ps.setString(1, brandName);
                        ps.setString(2, genericName);
                        ps.setString(3, hsnCode == null || hsnCode.isBlank() ? null : hsnCode);
                        ps.setString(4, categoryName);
                        ps.setString(5, manufacturerName);
                        ps.setString(6, drugSchedule == null || drugSchedule.isBlank() ? "H" : drugSchedule);
                        ps.setString(7, packSizeLabel);
                        ps.setString(8, unitName);
                        ps.setString(9, unitSymbol);
                        ps.setBigDecimal(10, mrp);
                        ps.setBigDecimal(11, ratio);
                        ps.setString(12, netContent);
                        ps.addBatch();
                        imported++;

                        if (imported % IMPORT_BATCH_SIZE == 0) {
                            ps.executeBatch();
                        }
                    } catch (Throwable t) {
                        failed++;
                        if (failed <= 10) { // Log first few errors in detail
                            logger.warn("Skipping malformed CSV line: [{}]. Error: {}", line, t.getMessage());
                        }
                    }
                }

                ps.executeBatch();
                conn.commit();
                logger.info("Medicine master seed completed: {} imported, {} failed rows skipped.", imported, failed);
            } catch (Exception e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(originalAutoCommit);
            }
        } catch (Exception e) {
            logger.error("Failed to seed medicine master from {}", sourceName, e);
        } finally {
            populationInProgress.set(false);
        }
    }

    private String[] splitCsvLine(String line) {
        return line.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)", -1);
    }

    private String read(String[] parts, int index) {
        if (index < 0 || index >= parts.length) {
            return null;
        }
        String value = parts[index];
        if (value == null) {
            return null;
        }
        value = value.trim();
        if (value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2) {
            value = value.substring(1, value.length() - 1).replace("\"\"", "\"");
        }
        return value.trim();
    }

    private String normalize(String[] parts, int index, int maxLength) {
        String value = read(parts, index);
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }

    private Map<String, Integer> buildHeaderIndex(String[] headerColumns) {
        Map<String, Integer> headerIndexes = new HashMap<>();
        for (int i = 0; i < headerColumns.length; i++) {
            String raw = headerColumns[i] == null ? "" : headerColumns[i].trim().toLowerCase(Locale.ENGLISH);
            if (raw.isEmpty()) continue;
            
            // Map common CSV variation patterns to our canonical keys using modern switch
            switch (raw) {
                case String s when s.contains("name") && !s.contains("manufacturer") -> headerIndexes.put("brand_name", i);
                case String s when s.contains("price") -> headerIndexes.put("mrp", i);
                case "short_composition1", "generic_name1" -> headerIndexes.put("generic_name1", i);
                case "short_composition2", "generic_name2" -> headerIndexes.put("generic_name2", i);
                case "type", "category" -> headerIndexes.put("category_name", i);
                case "manufacturer_name", "mfr_name" -> headerIndexes.put("manufacturer_name", i);
                case "pack_size_label" -> headerIndexes.put("pack_size_label", i);
                case "is_discontinued" -> headerIndexes.put("is_discontinued", i);
                default -> headerIndexes.put(raw, i);
            }
        }
        return headerIndexes;
    }

    private int resolveIndex(Map<String, Integer> headerIndexes, String key) {
        return headerIndexes.getOrDefault(key, -1);
    }

    private BigDecimal parseDecimal(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Map<String, Integer> resultSetColumns(ResultSet rs) throws SQLException {
        Map<String, Integer> columns = new HashMap<>();
        ResultSetMetaData metaData = rs.getMetaData();
        for (int i = 1; i <= metaData.getColumnCount(); i++) {
            columns.put(metaData.getColumnLabel(i).toLowerCase(Locale.ENGLISH), i);
        }
        return columns;
    }

    private String getOptionalString(ResultSet rs, Map<String, Integer> columns, String columnName) throws SQLException {
        if (!columns.containsKey(columnName.toLowerCase(Locale.ENGLISH))) {
            return null;
        }
        return rs.getString(columnName);
    }

    private BigDecimal getOptionalBigDecimal(ResultSet rs, Map<String, Integer> columns, String columnName) throws SQLException {
        if (!columns.containsKey(columnName.toLowerCase(Locale.ENGLISH))) {
            return null;
        }
        return rs.getBigDecimal(columnName);
    }
}
