package com.saitech.pos.dao;

import com.saitech.pos.model.MedicineMaster;
import com.saitech.pos.util.DatabaseUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class MedicineMasterDAO {
    private static final Logger logger = LoggerFactory.getLogger(MedicineMasterDAO.class);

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
        // Create table if not exists with production-grade medicines
        String schema = "CREATE TABLE IF NOT EXISTS medicine_master (" +
                "id SERIAL PRIMARY KEY, " +
                "brand_name VARCHAR(255) UNIQUE NOT NULL, " +
                "generic_name VARCHAR(500), " +
                "hsn_code VARCHAR(50), " +
                "category_name VARCHAR(100), " +
                "manufacturer_name VARCHAR(255), " +
                "drug_schedule VARCHAR(50)" +
                ");";

        try (Connection conn = DatabaseUtil.getConnection();
                Statement st = conn.createStatement()) {
            st.execute(schema);

            // PostgreSQL specific: Enable Trigram extension for fast partial search on vast
            // data
            try {
                st.execute("CREATE EXTENSION IF NOT EXISTS pg_trgm;");
                st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_brand_trgm ON medicine_master USING gin (brand_name gin_trgm_ops);");
                st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_generic_trgm ON medicine_master USING gin (generic_name gin_trgm_ops);");
                
                // Regular B-tree indexes for fast auto-population (SELECT DISTINCT)
                st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_cat_btree ON medicine_master (category_name);");
                st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_mfr_btree ON medicine_master (manufacturer_name);");
                st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_gen_btree ON medicine_master (generic_name);");
                st.execute("CREATE INDEX IF NOT EXISTS idx_medicine_master_hsn_btree ON medicine_master (hsn_code);");
            } catch (SQLException e) {
                logger.warn(
                        "PostgreSQL pg_trgm extension or index creation failed. Search may be slower on very large datasets.");
            }

            logger.info("Medicine Master Data schema initialized successfully (empty table, ready for CSV import).");

        } catch (SQLException e) {
            logger.error("Error initializing medicine master data", e);
        }
    }
}
