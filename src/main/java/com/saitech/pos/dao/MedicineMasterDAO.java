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
    private static final String CURATED_RESOURCE_PATH = "/data/medicines_curated.csv";
    private static final int IMPORT_BATCH_SIZE = 2500;

    public List<MedicineMaster> search(String query) {
        List<MedicineMaster> results = new ArrayList<>();
        String normalized = query != null ? query.trim() : "";
        if (normalized.isBlank()) {
            return results;
        }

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
        return results;
    }

    public void initializeMasterData() {
        try (Connection conn = DatabaseUtil.getConnection()) {
            ensureSchema(conn);
            if (isEmpty(conn)) {
                logger.info("Medicine master is empty. Starting initial population from resources...");
                populateDataFromResources(conn);
            }
            importCuratedFallbackData(conn);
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
            logger.info("Dropping heavy Trigram indexes for bulk import...");
            st.execute("DROP INDEX IF EXISTS idx_medicine_master_brand_trgm;");
            st.execute("DROP INDEX IF EXISTS idx_medicine_master_generic_trgm;");
        } catch (SQLException e) {
            logger.warn("Could not drop Trigram indexes: {}", e.getMessage());
        }
    }

    private boolean isEmpty(Connection conn) throws SQLException {
        // OPTIMIZATION: Use LIMIT 1 instead of COUNT(*) to avoid full table scan
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT 1 FROM medicine_master LIMIT 1")) {
            return !rs.next();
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

    private void importCuratedFallbackData(Connection conn) {
        try (InputStream in = getClass().getResourceAsStream(CURATED_RESOURCE_PATH)) {
            if (in == null) {
                logger.debug("Curated medicine fallback file not found: {}", CURATED_RESOURCE_PATH);
                return;
            }
            populateDataFromInputStream(conn, in, CURATED_RESOURCE_PATH);
        } catch (Exception e) {
            logger.error("Failed to import curated medicine fallback data from {}", CURATED_RESOURCE_PATH, e);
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
            
            // OPTIMIZATION: Drop high-overhead indexes only before initial mass insert
            boolean isInitialSeed = isEmpty(conn);
            if (isInitialSeed) {
                dropTrigramIndexes(conn);
            }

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

                        String hsnCode = normalize(parts, resolveIndex(headerIndexes, "hsn_code"), 50);
                        String categoryName = normalize(parts, resolveIndex(headerIndexes, "category_name"), 100);
                        String manufacturerName = normalize(parts, resolveIndex(headerIndexes, "manufacturer_name"), 255);
                        String drugSchedule = "H"; // Default
                        String packSizeLabel = normalize(parts, resolveIndex(headerIndexes, "pack_size_label"), 100);

                        // Agressively resolve missing unit characteristics upfront via Semantic Analysis
                        String explicitNetContent = read(parts, resolveIndex(headerIndexes, "net_content"));
                        String netContent = MedicineAutoFillUtil.chooseNetContent(explicitNetContent, packSizeLabel);
                        
                        String explicitUnitName = read(parts, resolveIndex(headerIndexes, "unit_name"));
                        String explicitUnitSymbol = read(parts, resolveIndex(headerIndexes, "unit_symbol"));
                        MedicineAutoFillUtil.UnitSuggestion unitSuggestion = MedicineAutoFillUtil.suggestUnit(
                                explicitUnitName, explicitUnitSymbol, packSizeLabel, brandName, genericName, netContent);
                        
                        String unitName = unitSuggestion != null ? unitSuggestion.unitName() : null;
                        String unitSymbol = unitSuggestion != null ? unitSuggestion.unitSymbol() : null;
                        
                        String explicitRatioStr = read(parts, resolveIndex(headerIndexes, "ratio"));
                        BigDecimal ratio = parseDecimal(explicitRatioStr);
                        if (ratio == null || ratio.compareTo(BigDecimal.ZERO) <= 0) {
                            ratio = MedicineAutoFillUtil.suggestRatio(packSizeLabel, unitSuggestion);
                        }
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
                            if (imported % 10000 == 0) {
                                logger.info("Imported {} medicine records so far...", imported);
                            }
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
                
                // CRITICAL PERFORMANCE FIX: Update Postgres statistics after bulk import
                // Without this, the query planner may choose sequential scans for search() queries
                try (Statement st = conn.createStatement()) {
                    logger.info("Updating database statistics for medicine_master...");
                    st.execute("ANALYZE medicine_master;");
                }
                
                logger.info("Medicine master seed completed: {} imported, {} failed rows skipped.", imported, failed);
            } catch (Exception e) {
                conn.rollback();
                throw e;
            } finally {
                // OPTIMIZATION: Recreate indexes regardless of success
                ensureIndexes(conn);
                conn.setAutoCommit(originalAutoCommit);
            }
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
