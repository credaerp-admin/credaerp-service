package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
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

    public void initializeMasterData() {
        String schema = "CREATE TABLE IF NOT EXISTS hsn_master (" +
                "id SERIAL PRIMARY KEY, " +
                "hsn_code VARCHAR(50) UNIQUE NOT NULL, " +
                "description TEXT, " +
                "cgst NUMERIC(5,2), " +
                "sgst NUMERIC(5,2), " +
                "igst NUMERIC(5,2)" +
                ");";

        try (Connection conn = DatabaseUtil.getConnection();
             Statement st = conn.createStatement()) {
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

            // Check if population is needed
            ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM hsn_master");
            if (rs.next() && rs.getInt(1) == 0) {
                logger.info("HSN Master table is empty. Attempting to populate data from local JSON resources...");
                populateDataFromResources();
            }

        } catch (SQLException e) {
            logger.error("Error initializing HSN master data schema", e);
        }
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
                        String hsn = node.path("hsn").asText().trim();
                        if (hsn.isEmpty()) continue;
                        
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
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    public List<HsnCode> search(String query) {
        List<HsnCode> results = new ArrayList<>();
        String sql = "SELECT * FROM hsn_master WHERE hsn_code ILIKE ? OR description ILIKE ? LIMIT 50";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            String pattern = "%" + query.trim() + "%";
            ps.setString(1, pattern);
            ps.setString(2, pattern);

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                HsnCode hsn = new HsnCode();
                hsn.setHsn(rs.getString("hsn_code"));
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
}
