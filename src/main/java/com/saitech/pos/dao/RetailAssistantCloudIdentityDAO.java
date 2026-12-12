package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/** Owns the generated per-store namespace used in the shared Firebase project. */
public class RetailAssistantCloudIdentityDAO {
    private static final Logger logger = LoggerFactory.getLogger(RetailAssistantCloudIdentityDAO.class);

    public UUID getOrCreateActiveKey() {
        int tenantId = TenantContext.getCurrentTenantId();
        String insert = "INSERT INTO retail_assistant_cloud_identity (tenant_id, cloud_tenant_key) "
                + "VALUES (?, ?) ON CONFLICT (tenant_id) DO NOTHING";
        String select = "SELECT cloud_tenant_key FROM retail_assistant_cloud_identity "
                + "WHERE tenant_id = ? AND status = 'ACTIVE'";
        try (Connection conn = DatabaseUtil.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(insert)) {
                ps.setInt(1, tenantId);
                ps.setObject(2, UUID.randomUUID());
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(select)) {
                ps.setInt(1, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return (UUID) rs.getObject(1);
                }
            }
            throw new IllegalStateException("No active cloud identity exists for tenant " + tenantId);
        } catch (SQLException e) {
            logger.error("Could not load retail assistant cloud identity for tenant {}", tenantId, e);
            throw new IllegalStateException("Could not initialize retail assistant cloud identity", e);
        }
    }
}
