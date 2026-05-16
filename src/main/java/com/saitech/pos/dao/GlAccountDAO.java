package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Chart of accounts for double-entry GL (per tenant).
 */
public class GlAccountDAO {
    private static final Logger logger = LoggerFactory.getLogger(GlAccountDAO.class);

    /**
     * Ensures the tenant has a full chart copied from tenant 1 template when empty.
     */
    public void ensureTenantAccounts(Connection conn, int tenantId) throws SQLException {
        String countSql = "SELECT COUNT(*) FROM gl_account WHERE tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(countSql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) {
                    return;
                }
            }
        }
        String copySql =
                "INSERT INTO gl_account (tenant_id, code, name, account_type, parent_id, is_active) " +
                "SELECT ?, code, name, account_type, NULL, TRUE FROM gl_account WHERE tenant_id = 1 " +
                "ON CONFLICT (tenant_id, code) DO NOTHING";
        try (PreparedStatement ps = conn.prepareStatement(copySql)) {
            ps.setInt(1, tenantId);
            int n = ps.executeUpdate();
            logger.info("GL chart seeded for tenant {} ({} rows)", tenantId, n);
        }
    }

    public Map<String, Integer> loadCodeToId(Connection conn, int tenantId) throws SQLException {
        String sql = "SELECT id, code FROM gl_account WHERE tenant_id = ? AND is_active = TRUE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, Integer> map = new HashMap<>();
                while (rs.next()) {
                    map.put(JdbcUtil.safeGetString(rs, "code"), rs.getInt("id"));
                }
                return map.isEmpty() ? Collections.emptyMap() : map;
            }
        }
    }

    public Map<String, Integer> loadCodeToIdForCurrentTenant() {
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection()) {
            ensureTenantAccounts(conn, tenantId);
            return loadCodeToId(conn, tenantId);
        } catch (SQLException e) {
            logger.error("Error loading GL accounts", e);
            return Collections.emptyMap();
        }
    }
}
