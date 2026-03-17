package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.*;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DrugScheduleDAO {
    private static final Logger logger = LoggerFactory.getLogger(DrugScheduleDAO.class);
    private static Map<String, String> warningCache = null;

    public Map<String, String> getScheduleWarnings() {
        if (warningCache != null) return warningCache;
        
        Map<String, String> warnings = new HashMap<>();
        String sql = "SELECT name, warning_message FROM drug_schedule WHERE is_active = true AND tenant_id = ?";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                warnings.put(rs.getString("name"), rs.getString("warning_message"));
            }
            warningCache = warnings;
            }
        } catch (SQLException e) {
            logger.error("Error loading drug schedule warnings", e);
        }
        return warnings;
    }

    public static void invalidateCache() {
        warningCache = null;
    }
}
