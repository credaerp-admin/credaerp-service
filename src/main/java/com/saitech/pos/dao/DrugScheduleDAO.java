package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.saitech.pos.util.QueryResultCache;

public class DrugScheduleDAO {
    private static final Logger logger = LoggerFactory.getLogger(DrugScheduleDAO.class);

    public Map<String, String> getScheduleWarnings() {
        int tenantId = TenantContext.getCurrentTenantId();
        String cacheKey = "tenant_" + tenantId + "_drug_schedules";

        Map<String, String> cached = QueryResultCache.getInstance().get(cacheKey);
        if (cached != null) {
            return cached;
        }

        Map<String, String> warnings = new HashMap<>();
        String sql = "SELECT name, warning_message FROM drug_schedule WHERE is_active = true AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    warnings.put(rs.getString("name"), rs.getString("warning_message"));
                }
            }
            // 24 hour TTL (86400 seconds)
            QueryResultCache.getInstance().put(cacheKey, warnings, 86400);
            logger.info("Drug schedules cached for 24 hours | Count: {}", warnings.size());
        } catch (SQLException e) {
            logger.error("Error loading drug schedule warnings", e);
        }
        return warnings;
    }

    public static void invalidateCache() {
        int tenantId = TenantContext.getCurrentTenantId();
        QueryResultCache.getInstance().invalidate("tenant_" + tenantId + "_drug_schedules");
    }
}
