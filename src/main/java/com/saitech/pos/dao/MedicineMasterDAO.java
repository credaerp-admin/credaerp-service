package com.saitech.pos.dao;

import com.saitech.pos.model.MedicineMaster;
import com.saitech.pos.util.DatabaseUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class MedicineMasterDAO {
    private static final Logger logger = LoggerFactory.getLogger(MedicineMasterDAO.class);
    private static final AtomicBoolean populationInProgress = new AtomicBoolean(false);
    private static final String RESOURCE_PATH = "/data/medicine_master_seed.csv";
    private static final int IMPORT_BATCH_SIZE = 2500;

    public List<MedicineMaster> search(String query) {
        List<MedicineMaster> results = new ArrayList<>();
        String sql = "SELECT * FROM medicine_master WHERE brand_name ILIKE ? OR generic_name ILIKE ? LIMIT 50";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            String pattern = "%" + query + "%";
            ps.setString(1, pattern);
            ps.setString(2, pattern);

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                MedicineMaster mm = new MedicineMaster();
                mm.setId(rs.getInt("id"));
                mm.setBrandName(rs.getString("brand_name"));
                mm.setGenericName(rs.getString("generic_name"));
                mm.setHsnCode(rs.getString("hsn_code"));
                mm.setCategoryName(rs.getString("category_name"));
                mm.setManufacturerName(rs.getString("manufacturer_name"));
                mm.setDrugSchedule(rs.getString("drug_schedule"));
                results.add(mm);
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
                populateDataFromResources(conn);
            }
            ensureIndexes(conn);
            logger.info("Medicine master schema and reference data are ready.");
        } catch (Exception e) {
            logger.error("Error initializing medicine master data", e);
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
                "drug_schedule VARCHAR(50)" +
                ");";

        try (Statement st = conn.createStatement()) {
            st.execute(schema);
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
        if (!populationInProgress.compareAndSet(false, true)) {
            logger.info("Medicine master population is already in progress. Skipping duplicate request.");
            return;
        }

        String insertSql = "INSERT INTO medicine_master (brand_name, generic_name, hsn_code, category_name, manufacturer_name, drug_schedule) " +
                "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (brand_name) DO NOTHING";

        try (InputStream in = getClass().getResourceAsStream(RESOURCE_PATH)) {
            if (in == null) {
                logger.error("Could not find {} in classpath. Medicine master cannot be seeded automatically.", RESOURCE_PATH);
                return;
            }

            boolean originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in));
                 PreparedStatement ps = conn.prepareStatement(insertSql)) {
                String line = reader.readLine();
                if (line == null) {
                    logger.warn("Medicine master seed file is empty.");
                    conn.commit();
                    return;
                }

                int imported = 0;
                while ((line = reader.readLine()) != null) {
                    if (line.trim().isEmpty()) {
                        continue;
                    }
                    String[] parts = splitCsvLine(line);
                    String brandName = normalize(parts, 0, 255);
                    if (brandName == null || brandName.isBlank()) {
                        continue;
                    }

                    String genericName = normalize(parts, 1, 500);
                    String hsnCode = HsnMasterDAO.normalizeHsnCode(read(parts, 2));
                    String categoryName = normalize(parts, 3, 100);
                    String manufacturerName = normalize(parts, 4, 255);
                    String drugSchedule = normalize(parts, 5, 50);

                    ps.setString(1, brandName);
                    ps.setString(2, genericName);
                    ps.setString(3, hsnCode.isBlank() ? null : hsnCode);
                    ps.setString(4, categoryName);
                    ps.setString(5, manufacturerName);
                    ps.setString(6, drugSchedule == null || drugSchedule.isBlank() ? "H" : drugSchedule);
                    ps.addBatch();
                    imported++;

                    if (imported % IMPORT_BATCH_SIZE == 0) {
                        ps.executeBatch();
                        logger.info("Seeded {} medicine master rows...", imported);
                    }
                }

                ps.executeBatch();
                conn.commit();
                logger.info("Medicine master seeded successfully from {} with {} rows queued.", RESOURCE_PATH, imported);
            } catch (Exception e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(originalAutoCommit);
            }
        } catch (Exception e) {
            logger.error("Failed to seed medicine master from {}", RESOURCE_PATH, e);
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
}
