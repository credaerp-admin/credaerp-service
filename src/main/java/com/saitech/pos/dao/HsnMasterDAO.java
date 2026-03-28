package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public class HsnMasterDAO {
    private static final Logger logger = LoggerFactory.getLogger(HsnMasterDAO.class);
    private static final AtomicBoolean populationInProgress = new AtomicBoolean(false);

    public static class HsnCode {
        private String hsn;
        private String description;
        private double cgst;
        private double sgst;
        private double igst;

        // Getters and Setters
        public String getHsn() { return hsn; }
        public void setHsn(String hsn) { this.hsn = hsn; }
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        public double getCgst() { return cgst; }
        public void setCgst(double cgst) { this.cgst = cgst; }
        public double getSgst() { return sgst; }
        public void setSgst(double sgst) { this.sgst = sgst; }
        public double getIgst() { return igst; }
        public void setIgst(double igst) { this.igst = igst; }
        
        @Override
        public String toString() {
            return hsn + " - " + description;
        }
    }

    public record ImportSummary(int importedCount, int skippedCount) {
    }

    public void initializeMasterData() {
        try (Connection conn = DatabaseUtil.getConnection()) {
            ensureSchema(conn, true);
        } catch (SQLException e) {
            logger.error("Error initializing HSN master data schema", e);
        }
    }

    private void ensureSchema(Connection conn, boolean populateIfEmpty) throws SQLException {
        String schema = "CREATE TABLE IF NOT EXISTS hsn_master (" +
                "id SERIAL PRIMARY KEY, " +
                "hsn_code VARCHAR(50) UNIQUE NOT NULL, " +
                "description TEXT, " +
                "cgst NUMERIC(5,2), " +
                "sgst NUMERIC(5,2), " +
                "igst NUMERIC(5,2)" +
                ");";

        try (Statement st = conn.createStatement()) {
            st.execute(schema);
            
            // Migration: Increase column length if it's an existing table
            try {
                st.execute("ALTER TABLE hsn_master ALTER COLUMN hsn_code TYPE VARCHAR(50);");
            } catch (SQLException e) {
                // Ignore if it fails (e.g. if column doesn't exist yet, which shouldn't happen after CREATE)
            }

            // Enable Trigram for fast search on description
            try {
                st.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm;");
                st.execute("CREATE INDEX IF NOT EXISTS idx_hsn_master_hsn_trgm ON hsn_master USING gin (hsn_code gin_trgm_ops);");
                st.execute("CREATE INDEX IF NOT EXISTS idx_hsn_master_desc_trgm ON hsn_master USING gin (description gin_trgm_ops);");
            } catch (SQLException e) {
                logger.warn("PostgreSQL pg_trgm extension creation failed for HSN Master.");
            }

            if (populateIfEmpty) {
                ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM hsn_master");
                if (rs.next() && rs.getInt(1) == 0) {
                    logger.info("HSN Master table is empty. Attempting to populate data from local JSON resources...");
                    populateDataFromResources();
                }
            }
        }
    }

    public static String normalizeHsnCode(String rawCode) {
        if (rawCode == null) {
            return "";
        }
        String normalized = rawCode.replaceAll("[^0-9]", "");
        return normalized == null ? "" : normalized.trim();
    }

    public static boolean isReportableHsnCode(String rawCode) {
        String normalized = normalizeHsnCode(rawCode);
        int length = normalized.length();
        return length == 4 || length == 6 || length == 8;
    }

    private void populateDataFromResources() {
        if (!populationInProgress.compareAndSet(false, true)) {
            logger.info("HSN master population is already in progress. Skipping duplicate request.");
            return;
        }

        // Run on a dedicated daemon worker so large bootstrap imports cannot contend with user-facing tasks
        Thread populationThread = new Thread(() -> {
            try (Connection conn = DatabaseUtil.getConnection();
                 InputStream in = getClass().getResourceAsStream("/data/hsn.json")) {
                
                if (in == null) {
                    logger.error("Could not find /data/hsn.json in classpath. HSN Master cannot be populated offline.");
                    return;
                }
                
                ObjectMapper mapper = new ObjectMapper();
                JsonNode rootArray = mapper.readTree(in);
                
                String insertSql = "INSERT INTO hsn_master (hsn_code, description, cgst, sgst, igst) " +
                                   "VALUES (?, ?, ?, ?, ?) ON CONFLICT (hsn_code) DO NOTHING";
                
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    int count = 0;
                    for (JsonNode node : rootArray) {
                        String hsn = normalizeHsnCode(node.path("hsn").asText());
                        if (!isReportableHsnCode(hsn)) continue;
                        
                        ps.setString(1, hsn);
                        ps.setString(2, node.path("description").asText());
                        
                        // Handling possible empty or non-numeric tax values in JSON
                        ps.setDouble(3, parseTax(node.path("CGST").asText()));
                        ps.setDouble(4, parseTax(node.path("SGST").asText()));
                        ps.setDouble(5, parseTax(node.path("IGST").asText()));
                        
                        ps.addBatch();
                        count++;
                        
                        if (count % 1000 == 0) {
                            ps.executeBatch();
                        }
                    }
                    ps.executeBatch(); // final batch
                    conn.commit();
                    logger.info("Successfully populated {} HSN codes from local resource.", count);
                } catch (SQLException e) {
                    conn.rollback();
                    logger.error("Database error while populating HSN data from resource", e);
                } finally {
                    conn.setAutoCommit(true);
                }
            } catch (Exception e) {
                logger.error("Failed to fetch and process local HSN JSON data", e);
            } finally {
                populationInProgress.set(false);
            }
        }, "HSN-Populate-Thread");
        populationThread.setDaemon(true);
        populationThread.start();
    }

    private double parseTax(String value) {
        if (value == null || value.trim().isEmpty() || value.equalsIgnoreCase("Nil") || value.equalsIgnoreCase("-")) {
            return 0.0;
        }
        try {
            return Double.parseDouble(value.trim().replace("%", "").replace(",", ""));
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    public List<HsnCode> search(String query) {
        List<HsnCode> results = new ArrayList<>();
        String trimmedQuery = query == null ? "" : query.trim();
        String normalizedDigits = normalizeHsnCode(trimmedQuery);
        boolean numericSearch = !normalizedDigits.isEmpty();
        String sql = numericSearch
                ? "SELECT * FROM hsn_master " +
                  "WHERE regexp_replace(COALESCE(hsn_code, ''), '[^0-9]', '', 'g') LIKE ? " +
                  "ORDER BY LENGTH(regexp_replace(COALESCE(hsn_code, ''), '[^0-9]', '', 'g')), hsn_code LIMIT 50"
                : "SELECT * FROM hsn_master WHERE description ILIKE ? ORDER BY hsn_code LIMIT 50";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            String pattern = "%" + (numericSearch ? normalizedDigits : trimmedQuery) + "%";
            ps.setString(1, pattern);

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                String normalizedCode = normalizeHsnCode(rs.getString("hsn_code"));
                if (!isReportableHsnCode(normalizedCode)) {
                    continue;
                }
                HsnCode hsn = new HsnCode();
                hsn.setHsn(normalizedCode);
                hsn.setDescription(rs.getString("description"));
                hsn.setCgst(rs.getDouble("cgst"));
                hsn.setSgst(rs.getDouble("sgst"));
                hsn.setIgst(rs.getDouble("igst"));
                results.add(hsn);
            }
        } catch (SQLException e) {
            logger.error("Error searching HSN Master with query: {}", query, e);
        }
        return results;
    }

    public ImportSummary importFromCsv(File file, java.util.function.Consumer<Integer> progressCallback) {
        if (file == null) {
            return new ImportSummary(0, 0);
        }

        String upsertSql = "INSERT INTO hsn_master (hsn_code, description, cgst, sgst, igst) " +
                "VALUES (?, ?, ?, ?, ?) " +
                "ON CONFLICT (hsn_code) DO UPDATE SET " +
                "description = EXCLUDED.description, cgst = EXCLUDED.cgst, sgst = EXCLUDED.sgst, igst = EXCLUDED.igst";

        int imported = 0;
        int skipped = 0;

        try (Connection conn = DatabaseUtil.getConnection();
             BufferedReader reader = new BufferedReader(new FileReader(file))) {
            ensureSchema(conn, false);

            boolean originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(upsertSql)) {
                String firstLine = reader.readLine();
                if (firstLine == null) {
                    return new ImportSummary(0, 0);
                }

                String[] firstRow = splitCsvLine(firstLine);
                HeaderMapping mapping = detectHeaderMapping(firstRow);
                boolean firstRowIsHeader = mapping.hasHeader();
                if (!firstRowIsHeader) {
                    mapping = HeaderMapping.defaultMapping();
                    boolean queued = maybeQueueRecord(ps, firstRow, mapping);
                    if (queued) {
                        imported++;
                    } else {
                        skipped++;
                    }
                }

                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.trim().isEmpty()) {
                        continue;
                    }
                    String[] parts = splitCsvLine(line);
                    if (maybeQueueRecord(ps, parts, mapping)) {
                        imported++;
                        if (imported % 1000 == 0) {
                            ps.executeBatch();
                            if (progressCallback != null) {
                                progressCallback.accept(imported);
                            }
                        }
                    } else {
                        skipped++;
                    }
                }

                ps.executeBatch();
                conn.commit();
                return new ImportSummary(imported, skipped);
            } catch (Exception e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(originalAutoCommit);
            }
        } catch (Exception e) {
            logger.error("Error importing HSN CSV from {}", file.getAbsolutePath(), e);
            return new ImportSummary(imported, skipped);
        }
    }

    public HsnCode findByCode(String rawCode) {
        String normalized = normalizeHsnCode(rawCode);
        if (!isReportableHsnCode(normalized)) {
            return null;
        }

        for (String candidate : buildLookupCandidates(normalized)) {
            HsnCode match = findExactNormalizedCode(candidate);
            if (match != null) {
                return match;
            }
        }
        return null;
    }

    private HsnCode findExactNormalizedCode(String normalizedCode) {
        String sql = "SELECT * FROM hsn_master " +
                "WHERE regexp_replace(COALESCE(hsn_code, ''), '[^0-9]', '', 'g') = ? LIMIT 1";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, normalizedCode);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                HsnCode hsn = new HsnCode();
                hsn.setHsn(normalizeHsnCode(rs.getString("hsn_code")));
                hsn.setDescription(rs.getString("description"));
                hsn.setCgst(rs.getDouble("cgst"));
                hsn.setSgst(rs.getDouble("sgst"));
                hsn.setIgst(rs.getDouble("igst"));
                return hsn;
            }
        } catch (SQLException e) {
            logger.error("Error finding HSN code {}", normalizedCode, e);
        }
        return null;
    }

    private List<String> buildLookupCandidates(String normalizedCode) {
        List<String> candidates = new ArrayList<>();
        candidates.add(normalizedCode);
        if (normalizedCode.length() >= 8) {
            candidates.add(normalizedCode.substring(0, 6));
            candidates.add(normalizedCode.substring(0, 4));
        } else if (normalizedCode.length() >= 6) {
            candidates.add(normalizedCode.substring(0, 4));
        }
        return candidates.stream().distinct().toList();
    }

    private boolean maybeQueueRecord(PreparedStatement ps, String[] parts, HeaderMapping mapping) throws SQLException {
        String hsn = normalizeHsnCode(valueAt(parts, mapping.hsnIndex()));
        if (!isReportableHsnCode(hsn)) {
            return false;
        }

        ps.setString(1, hsn);
        ps.setString(2, safeTrim(valueAt(parts, mapping.descriptionIndex())));
        ps.setDouble(3, parseTax(valueAt(parts, mapping.cgstIndex())));
        ps.setDouble(4, parseTax(valueAt(parts, mapping.sgstIndex())));
        ps.setDouble(5, parseTax(valueAt(parts, mapping.igstIndex())));
        ps.addBatch();
        return true;
    }

    private HeaderMapping detectHeaderMapping(String[] firstRow) {
        Map<String, Integer> headerMap = new HashMap<>();
        for (int i = 0; i < firstRow.length; i++) {
            headerMap.put(normalizeHeader(firstRow[i]), i);
        }

        Integer hsnIdx = firstMatchingIndex(headerMap, "hsn", "hsncode", "hsncod", "code");
        Integer descIdx = firstMatchingIndex(headerMap, "description", "goodsdescription", "servicedescription", "itemdescription");
        Integer cgstIdx = firstMatchingIndex(headerMap, "cgst", "centraltax");
        Integer sgstIdx = firstMatchingIndex(headerMap, "sgst", "statetax");
        Integer igstIdx = firstMatchingIndex(headerMap, "igst", "integratedtax");

        if (hsnIdx == null || descIdx == null) {
            return new HeaderMapping(-1, -1, -1, -1, -1);
        }

        return new HeaderMapping(hsnIdx, descIdx, cgstIdx != null ? cgstIdx : -1, sgstIdx != null ? sgstIdx : -1, igstIdx != null ? igstIdx : -1);
    }

    private Integer firstMatchingIndex(Map<String, Integer> headerMap, String... candidates) {
        for (String candidate : candidates) {
            if (headerMap.containsKey(candidate)) {
                return headerMap.get(candidate);
            }
        }
        return null;
    }

    private String normalizeHeader(String header) {
        return header == null ? "" : header.toLowerCase().replaceAll("[^a-z0-9]", "");
    }

    private String valueAt(String[] parts, int index) {
        if (index < 0 || parts == null || index >= parts.length) {
            return "";
        }
        String value = parts[index] == null ? "" : parts[index].trim();
        if (value.startsWith("\"") && value.endsWith("\"") && value.length() >= 2) {
            value = value.substring(1, value.length() - 1).replace("\"\"", "\"");
        }
        return value.trim();
    }

    private String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }

    private String[] splitCsvLine(String line) {
        return line.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)", -1);
    }

    private record HeaderMapping(int hsnIndex, int descriptionIndex, int cgstIndex, int sgstIndex, int igstIndex) {
        private boolean hasHeader() {
            return hsnIndex >= 0 && descriptionIndex >= 0;
        }

        private static HeaderMapping defaultMapping() {
            return new HeaderMapping(0, 1, 2, 3, 4);
        }
    }
}
