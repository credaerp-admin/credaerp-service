package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

public class GstAuditDAO {
    private static final Logger logger = LoggerFactory.getLogger(GstAuditDAO.class);

    /**
     * Logs retrospective amendments or tax overrides into the gst_audit_trail table.
     */
    public static void logAuditTrail(String taxPeriod, String changeType, String affectedEntityType, 
                                     Integer affectedEntityId, String oldValueJson, String newValueJson, 
                                     Integer quantityAffected, String changeReason, Integer changedBy) {
        String sql = "INSERT INTO gst_audit_trail " +
                     "(tenant_id, tax_period, change_type, affected_entity_type, affected_entity_id, " +
                     "old_value, new_value, quantity_affected, change_reason, changed_by) " +
                     "VALUES (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, taxPeriod);
            ps.setString(3, changeType);
            ps.setString(4, affectedEntityType);
            ps.setObject(5, affectedEntityId);
            ps.setString(6, oldValueJson);
            ps.setString(7, newValueJson);
            ps.setObject(8, quantityAffected);
            ps.setString(9, changeReason);
            ps.setObject(10, changedBy);

            ps.executeUpdate();
            logger.info("Successfully logged GST audit trail entry for " + changeType);
        } catch (SQLException e) {
            logger.error("Failed to log GST audit trail", e);
        }
    }
}
