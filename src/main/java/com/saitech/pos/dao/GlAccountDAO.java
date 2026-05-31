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
import java.util.concurrent.ConcurrentHashMap;

/**
 * Chart of accounts for double-entry GL (per tenant).
 */
public class GlAccountDAO {
    private static final Logger logger = LoggerFactory.getLogger(GlAccountDAO.class);

    // FIX G-3: Session-level cache for GL account code→ID map to avoid redundant DB round-trips.
    // Cache is invalidated on any account modification via invalidateCache().
    private static final ConcurrentHashMap<Integer, Map<String, Integer>> accountCache = new ConcurrentHashMap<>();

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
                "SELECT ?, code, name, account_type, NULL, TRUE FROM gl_account_template " +
                "ON CONFLICT (tenant_id, code) DO NOTHING";
        try (PreparedStatement ps = conn.prepareStatement(copySql)) {
            ps.setInt(1, tenantId);
            int n = ps.executeUpdate();
            if (n == 0) {
                throw new SQLException("GL account template is empty; run Flyway V53 before tenant bootstrap.");
            }
            logger.info("GL chart seeded for tenant {} ({} rows)", tenantId, n);
            // Seeding creates new accounts — invalidate cache so next load picks them up
            invalidateCache(tenantId);
        }
    }

    public Map<String, Integer> loadCodeToId(Connection conn, int tenantId) throws SQLException {
        // FIX G-3: Return from cache if available — avoids one SELECT per GL posting call
        Map<String, Integer> cached = accountCache.get(tenantId);
        if (cached != null) {
            return cached;
        }
        String sql = "SELECT id, code FROM gl_account WHERE tenant_id = ? AND is_active = TRUE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, Integer> map = new HashMap<>();
                while (rs.next()) {
                    map.put(JdbcUtil.safeGetString(rs, "code"), rs.getInt("id"));
                }
                Map<String, Integer> result = map.isEmpty() ? Collections.emptyMap() : Collections.unmodifiableMap(map);
                if (!result.isEmpty()) {
                    accountCache.put(tenantId, result);
                }
                return result;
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

    /**
     * Invalidates the cached account map for a tenant.
     * Call this whenever GL accounts are created, updated, or deactivated.
     */
    public static void invalidateCache(int tenantId) {
        accountCache.remove(tenantId);
        logger.debug("GL account cache invalidated for tenant {}", tenantId);
    }

    /**
     * Clears the entire cache (e.g., on application startup or tenant switch).
     */
    public static void clearAllCache() {
        accountCache.clear();
    }
}
