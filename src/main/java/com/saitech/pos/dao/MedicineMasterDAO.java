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
import com.saitech.pos.util.CacheManager;
import java.util.concurrent.atomic.AtomicBoolean;

public class MedicineMasterDAO {
    private static final Logger logger = LoggerFactory.getLogger(MedicineMasterDAO.class);
    private static final AtomicBoolean populationInProgress = new AtomicBoolean(false);
    private static final String RESOURCE_PATH = "/data/medicines.csv";
    private static final String CURATED_RESOURCE_PATH = "/data/medicines_curated.csv";
    private static final int IMPORT_BATCH_SIZE = 2500;

    public List<MedicineMaster> search(String query) {
        String normalized = query != null ? query.trim() : "";
        if (normalized.isBlank()) {
            return new ArrayList<>();
        }

        String cacheKey = "medicine_master_search_" + normalized.toLowerCase();
        List<MedicineMaster> cached = CacheManager.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        List<MedicineMaster> results = new ArrayList<>();

        // CRITICAL OPTIMIZATION: Use UNION to avoid CASE in ORDER BY (was 2.8 seconds!)
        // Separates prefix matches from substring matches for better index usage
        // Note: ORDER BY column || '' prevents the Postgres planner from doing an expensive sequential
        // scan on the standard b-tree index when it should be using the GIN trigram index instead.
        // OPTIMIZATION: Select specific columns and use ILIKE with trigram support
        String sql = "(SELECT id, brand_name, generic_name, hsn_code, category_name, manufacturer_name, drug_schedule, " +
                "       pack_size_label, unit_name, unit_symbol, mrp, ratio, net_content " +
                "FROM medicine_master " +
                "WHERE brand_name ILIKE ? " +
                "ORDER BY brand_name ASC LIMIT 25) " +
                "UNION ALL " +
                "(SELECT id, brand_name, generic_name, hsn_code, category_name, manufacturer_name, drug_schedule, " +
                "       pack_size_label, unit_name, unit_symbol, mrp, ratio, net_content " +
                "FROM medicine_master " +
                "WHERE generic_name ILIKE ? AND brand_name NOT ILIKE ? " +
                "ORDER BY generic_name ASC LIMIT 25)";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            
            String prefixPattern = normalized + "%";

            ps.setString(1, prefixPattern);
            ps.setString(2, prefixPattern);
            ps.setString(3, prefixPattern);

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
        
        CacheManager.put(cacheKey, results, 60000); // Cache for 1 minute
        return results;
    }

    public void initializeMasterData() {
        boolean empty = false;
        try (Connection conn = DatabaseUtil.getConnection()) {
            ensureSchema(conn);
            empty = isEmpty(conn);
        } catch (Exception e) {
            logger.error("Error during medicine master schema initialization", e);
            return;
        }

        if (empty) {
            logger.info("SYSTEM STARTUP_JOB action=seed_medicine_master status=started");
            populateDataFromResources();
        }
        
        importCuratedFallbackData();

        try (Connection conn = DatabaseUtil.getConnection()) {
            ensureIndexes(conn);
            logger.info("SYSTEM STARTUP_JOB action=seed_medicine_master status=ready");
        } catch (Exception e) {
            logger.error("Error during medicine master index maintenance", e);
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
        logger.info("JOB DATA_IMPORT action=import_medicine_master source=\"{}\"", file.getAbsolutePath());
        try (java.io.InputStream in = new java.io.FileInputStream(file)) {
            populateDataFromInputStream(in, file.getName());
            CacheManager.removeByPrefix("medicine_master_search_");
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
            // Standard B-Tree indexes for prefix matching and sorting
            st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_brand_btree ON medicine_master (brand_name);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_generic_btree ON medicine_master (generic_name);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_cat_btree ON medicine_master (category_name);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_mfr_btree ON medicine_master (manufacturer_name);");
            
            // Trigram indexes for fuzzy searching
            st.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm;");
            st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_brand_trgm ON medicine_master USING gin (brand_name gin_trgm_ops);");
            st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_generic_trgm ON medicine_master USING gin (generic_name gin_trgm_ops);");
        } catch (SQLException e) {
            logger.warn("Medicine master index creation failed.", e);
        }
    }

    private void dropTrigramIndexes(Connection conn) {
        try (Statement st = conn.createStatement()) {
            logger.info("DB INDEX_MAINTENANCE action=drop_trigram_indexes context=bulk_import");
            st.execute("DROP INDEX IF EXISTS idx_medicine_master_brand_trgm;");
            st.execute("DROP INDEX IF EXISTS idx_medicine_master_generic_trgm;");
        } catch (SQLException e) {
            logger.warn("Could not drop Trigram indexes: {}", e.getMessage());
        }
    }

    private boolean isEmpty(Connection conn) throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT 1 FROM medicine_master LIMIT 1")) {
            return !rs.next();
        }
    }

    private void populateDataFromResources() {
        try (InputStream in = getClass().getResourceAsStream(RESOURCE_PATH)) {
            if (in == null) {
                logger.error("Could not find {} in classpath. Medicine master cannot be seeded automatically.", RESOURCE_PATH);
                return;
            }
            populateDataFromInputStream(in, RESOURCE_PATH);
        } catch (Exception e) {
            logger.error("Failed to seed medicine master from {}", RESOURCE_PATH, e);
        }
    }

    private void importCuratedFallbackData() {
        try (InputStream in = getClass().getResourceAsStream(CURATED_RESOURCE_PATH)) {
            if (in == null) {
                logger.debug("Curated medicine fallback file not found: {}", CURATED_RESOURCE_PATH);
                return;
            }
            populateDataFromInputStream(in, CURATED_RESOURCE_PATH);
        } catch (Exception e) {
            logger.error("Failed to import curated medicine fallback data from {}", CURATED_RESOURCE_PATH, e);
        }
    }

    private void populateDataFromInputStream(InputStream in, String sourceName) {
        if (!populationInProgress.compareAndSet(false, true)) {
            logger.warn("JOB DATA_IMPORT action=skip_duplicate_import source={}", sourceName);
            return;
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in))) {
            String headerLine = reader.readLine();
            if (headerLine == null) return;
            Map<String, Integer> headerIndexes = buildHeaderIndex(splitCsvLine(headerLine));

            int imported = 0;
            int failed = 0;
            String line;
            
            boolean moreLines = true;
            while (moreLines) {
                try (Connection conn = DatabaseUtil.getConnection()) {
                    conn.setAutoCommit(false);
                    String insertSql = "INSERT INTO medicine_master (brand_name, generic_name, hsn_code, category_name, manufacturer_name, drug_schedule, pack_size_label, unit_name, unit_symbol, mrp, ratio, net_content) " +
                                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                                     "ON CONFLICT (brand_name) DO UPDATE SET brand_name = EXCLUDED.brand_name";
                    
                    try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                        int batchCount = 0;
                        while (batchCount < 10000 && (line = reader.readLine()) != null) {
                            try {
                                String[] parts = splitCsvLine(line);
                                String brandName = normalize(parts, resolveIndex(headerIndexes, "brand_name"), 255);
                                if (brandName == null || brandName.isBlank()) continue;
                                
                                ps.setString(1, brandName);
                                ps.setString(2, normalize(parts, resolveIndex(headerIndexes, "generic_name1"), 500));
                                ps.setString(3, normalize(parts, resolveIndex(headerIndexes, "hsn_code"), 50));
                                ps.setString(4, normalize(parts, resolveIndex(headerIndexes, "category_name"), 100));
                                ps.setString(5, normalize(parts, resolveIndex(headerIndexes, "manufacturer_name"), 255));
                                ps.setString(6, "H");
                                ps.setString(7, normalize(parts, resolveIndex(headerIndexes, "pack_size_label"), 100));
                                ps.setString(8, null);
                                ps.setString(9, null);
                                ps.setBigDecimal(10, parseDecimal(read(parts, resolveIndex(headerIndexes, "mrp"))));
                                ps.setBigDecimal(11, BigDecimal.ONE);
                                ps.setString(12, null);
                                
                                ps.addBatch();
                                batchCount++;
                                imported++;
                            } catch (Exception e) { failed++; }
                        }
                        
                        if (batchCount > 0) {
                            ps.executeBatch();
                            conn.commit();
                            logger.info("JOB DATA_IMPORT action=progress records_imported={}", imported);
                        } else {
                            moreLines = false;
                        }
                    }
                } catch (SQLException e) {
                    logger.error("Database error during mass import", e);
                    moreLines = false;
                }
            }
            
            try (Connection conn = DatabaseUtil.getConnection()) {
                ensureIndexes(conn);
                try (Statement st = conn.createStatement()) {
                    st.execute("ANALYZE medicine_master;");
                }
            }
            logger.info("JOB DATA_IMPORT action=completed records_imported={} failed={}", imported, failed);
        } catch (Exception e) {
            logger.error("Failed to seed medicine master from {}", sourceName, e);
        } finally {
            populationInProgress.set(false);
        }
    }

    private String[] splitCsvLine(String line) {
        java.util.List<String> tokens = new java.util.ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
                sb.append(c);
            } else if (c == ',' && !inQuotes) {
                tokens.add(sb.toString());
                sb.setLength(0);
            } else {
                sb.append(c);
            }
        }
        tokens.add(sb.toString());
        return tokens.toArray(new String[0]);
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
            
            // Priority 1: Exact matches for our canonical keys
            // Flexible mapping with partial matches to handle special characters like (₹) or different naming conventions
            if (raw.contains("brand") || raw.contains("item_name") || raw.equals("name")) { 
                headerIndexes.put("brand_name", i); continue; 
            }
            if (raw.contains("composition") || raw.contains("generic") || raw.equals("salt")) {
                if (!headerIndexes.containsKey("generic_name1")) {
                    headerIndexes.put("generic_name1", i);
                } else {
                    headerIndexes.put("generic_name2", i);
                }
                continue;
            }
            if (raw.contains("manufacturer") || raw.contains("mfr")) { 
                headerIndexes.put("manufacturer_name", i); continue; 
            }
            if (raw.contains("category") || raw.equals("type")) { 
                headerIndexes.put("category_name", i); continue; 
            }
            if (raw.contains("discontinued")) { 
                headerIndexes.put("is_discontinued", i); continue; 
            }
            if (raw.contains("mrp") || raw.contains("price") || raw.contains("rate")) { 
                headerIndexes.put("mrp", i); continue; 
            }
            if (raw.contains("pack") || raw.contains("packing")) { 
                headerIndexes.put("pack_size_label", i); continue; 
            }
            if (raw.contains("unit") && !raw.contains("symbol")) { 
                headerIndexes.put("unit_name", i); continue; 
            }
            if (raw.contains("unit") && raw.contains("symbol")) { 
                headerIndexes.put("unit_symbol", i); continue; 
            }
            if (raw.contains("content") || raw.contains("strength")) { 
                headerIndexes.put("net_content", i); continue; 
            }
            if (raw.contains("ratio") || raw.contains("multiplier")) { 
                headerIndexes.put("ratio", i); continue; 
            }
            if (raw.contains("hsn")) { 
                headerIndexes.put("hsn_code", i); continue; 
            }

            // Priority 2: Pattern-based fallback (maintained for backward compatibility with 3rd party CSVs)
            switch (raw) {
                case String s when s.contains("name") && !s.contains("manufacturer") && !s.contains("category") && !headerIndexes.containsKey("brand_name") -> headerIndexes.put("brand_name", i);
                case String s when s.contains("price") && !headerIndexes.containsKey("mrp") -> headerIndexes.put("mrp", i);
                default -> { if (!headerIndexes.containsKey(raw)) headerIndexes.put(raw, i); }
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
