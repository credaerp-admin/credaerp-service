package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.saitech.pos.util.BackgroundTaskManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;

/**
 * Audit Trail DAO — logs all critical operations for regulatory compliance.
 * Required by Indian Drugs & Cosmetics Act for pharmacy record-keeping.
 */
public class AuditDAO {
    private static final Logger logger = LoggerFactory.getLogger(AuditDAO.class);
    private static java.util.concurrent.Executor testExecutor;

    /**
     * @deprecated For testing purposes only.
     */
    @Deprecated
    public static void setExecutor(java.util.concurrent.Executor executor) {
        testExecutor = executor;
    }

    private void submitTask(Runnable task) {
        if (testExecutor != null) {
            testExecutor.execute(task);
        } else {
            BackgroundTaskManager.submit(task);
        }
    }

    private boolean hasPersistableUser(com.saitech.pos.model.User user) {
        return user != null && user.getId() > 0;
    }

    private String resolveUsername(com.saitech.pos.model.User user) {
        if (user != null && user.getUsername() != null && !user.getUsername().isBlank()) {
            return user.getUsername();
        }
        return "SYSTEM";
    }

    private String calculateHash(String previousHash, String tableName, int recordId, String action, String description, Integer userId, int tenantId) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String input = (previousHash == null ? "" : previousHash) + "|" +
                           tableName + "|" + recordId + "|" + action + "|" + 
                           (description == null ? "" : description) + "|" +
                           (userId == null ? "" : userId) + "|" + tenantId;
            byte[] encodedhash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder(2 * encodedhash.length);
            for (byte b : encodedhash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) {
                    hexString.append('0');
                }
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (NoSuchAlgorithmException e) {
            logger.error("SHA-256 not found", e);
            return null;
        }
    }

    private String getLatestHash(Connection conn, int tenantId) throws SQLException {
        // FIX AU-1: Use SELECT FOR UPDATE to prevent concurrent audit writers from reading
        // the same previous_hash and creating a broken/duplicate chain link.
        // The lock is held until the inserting transaction commits.
        String sql = "SELECT current_hash FROM audit_log WHERE tenant_id = ? ORDER BY id DESC LIMIT 1 FOR UPDATE SKIP LOCKED";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("current_hash");
                }
            }
        }
        return null;
    }

    public void log(String tableName, int recordId, String action, String description) {
        final int tenantId = TenantContext.getCurrentTenantId();
        final com.saitech.pos.model.User user = SessionManager.getCurrentUser();
        
        submitTask(() -> {
            try (Connection conn = DatabaseUtil.getConnection()) {
                String prevHash = getLatestHash(conn, tenantId);
                Integer resolvedUserId = hasPersistableUser(user) ? user.getId() : null;
                String currentHash = calculateHash(prevHash, tableName, recordId, action, description, resolvedUserId, tenantId);

                String sql = "INSERT INTO audit_log (table_name, record_id, action, description, user_id, username, tenant_id, previous_hash, current_hash) " +
                             "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, tableName);
                    ps.setInt(2, recordId);
                    ps.setString(3, action);
                    ps.setString(4, description);

                    if (resolvedUserId != null) {
                        ps.setInt(5, resolvedUserId);
                        ps.setString(6, resolveUsername(user));
                    } else {
                        ps.setNull(5, Types.INTEGER);
                        ps.setString(6, resolveUsername(user));
                    }

                    ps.setInt(7, tenantId);
                    ps.setString(8, prevHash);
                    ps.setString(9, currentHash);
                    ps.executeUpdate();
                }
            } catch (SQLException e) {
                logger.error("Async audit log error for table {}: {}", tableName, e.getMessage());
            }
        });
    }

    public void log(Connection conn, String tableName, int recordId, String action, String description) {
        int tenantId = TenantContext.getCurrentTenantId();
        com.saitech.pos.model.User user = SessionManager.getCurrentUser();
        Integer resolvedUserId = hasPersistableUser(user) ? user.getId() : null;

        String sql = "INSERT INTO audit_log (table_name, record_id, action, description, user_id, username, tenant_id, previous_hash, current_hash) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            String prevHash = getLatestHash(conn, tenantId);
            String currentHash = calculateHash(prevHash, tableName, recordId, action, description, resolvedUserId, tenantId);
            ps.setString(1, tableName);
            ps.setInt(2, recordId);
            ps.setString(3, action);
            ps.setString(4, description);

            if (resolvedUserId != null) {
                ps.setInt(5, resolvedUserId);
                ps.setString(6, resolveUsername(user));
            } else {
                ps.setNull(5, Types.INTEGER);
                ps.setString(6, resolveUsername(user));
            }

            ps.setInt(7, tenantId);
            ps.setString(8, prevHash);
            ps.setString(9, currentHash);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Audit log error for table {}: {}", tableName, e.getMessage());
        }
    }

    public void logWithValues(String tableName, int recordId, String action,
                              String oldValues, String newValues, String description) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            logWithValues(conn, tableName, recordId, action, oldValues, newValues, description);
        } catch (SQLException e) {
            logger.error("Audit log connection error: {}", e.getMessage());
        }
    }

    public void logWithValues(Connection conn, String tableName, int recordId, String action,
                              String oldValues, String newValues, String description) {
        int tenantId = TenantContext.getCurrentTenantId();
        com.saitech.pos.model.User user = SessionManager.getCurrentUser();
        Integer resolvedUserId = hasPersistableUser(user) ? user.getId() : null;

        String sql = "INSERT INTO audit_log (table_name, record_id, action, old_values, new_values, " +
                     "description, user_id, username, tenant_id, previous_hash, current_hash) VALUES (?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            String prevHash = getLatestHash(conn, tenantId);
            String currentHash = calculateHash(prevHash, tableName, recordId, action, description, resolvedUserId, tenantId);
            ps.setString(1, tableName);
            ps.setInt(2, recordId);
            ps.setString(3, action);
            ps.setString(4, oldValues);
            ps.setString(5, newValues);
            ps.setString(6, description);

            if (resolvedUserId != null) {
                ps.setInt(7, resolvedUserId);
                ps.setString(8, resolveUsername(user));
            } else {
                ps.setNull(7, Types.INTEGER);
                ps.setString(8, resolveUsername(user));
            }

            ps.setInt(9, tenantId);
            ps.setString(10, prevHash);
            ps.setString(11, currentHash);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Audit log error: {}", e.getMessage());
        }
    }

    /**
     * Log login attempts — offloaded to background worker to prevent UI freezes.
     */
    public void logLogin(String username, boolean success) {
        int tenantId = TenantContext.getCurrentTenantId();
        submitTask(() -> {
            try (Connection conn = DatabaseUtil.getConnection()) {
                // FIX AU-3: Resolve user ID from username so login events are traceable to a specific user record
                int resolvedUserId = 0;
                String userIdSql = "SELECT id FROM app_user WHERE username = ? AND tenant_id = ? LIMIT 1";
                try (PreparedStatement psUser = conn.prepareStatement(userIdSql)) {
                    psUser.setString(1, username);
                    psUser.setInt(2, tenantId);
                    try (ResultSet rs = psUser.executeQuery()) {
                        if (rs.next()) resolvedUserId = rs.getInt(1);
                    }
                }
                String action = success ? "LOGIN" : "LOGIN_FAILED";
                String description = success ? "User logged in successfully" : "Failed login attempt";
                String prevHash = getLatestHash(conn, tenantId);
                String currentHash = calculateHash(prevHash, "app_user", resolvedUserId, action, description, resolvedUserId > 0 ? resolvedUserId : null, tenantId);
                // FIX AU-3: Include record_id (= user ID) and user_id so logins can be user-scoped in audit queries
                String sql = "INSERT INTO audit_log (table_name, record_id, action, description, user_id, username, tenant_id, previous_hash, current_hash) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setString(1, "app_user");
                    ps.setInt(2, resolvedUserId);
                    ps.setString(3, action);
                    ps.setString(4, description);
                    if (resolvedUserId > 0) {
                        ps.setInt(5, resolvedUserId);
                    } else {
                        ps.setNull(5, Types.INTEGER);
                    }
                    ps.setString(6, username);
                    ps.setInt(7, tenantId);
                    ps.setString(8, prevHash);
                    ps.setString(9, currentHash);
                    ps.executeUpdate();
                }
            } catch (SQLException e) {
                logger.error("Async login audit error: {}", e.getMessage());
            }
        });
    }

    /**
     * Get audit logs with filters
     */
    public List<Map<String, Object>> getAuditLogs(LocalDate from, LocalDate to, 
                                                    String tableFilter, String actionFilter, String userFilter) {
        StringBuilder sql = new StringBuilder(
            "SELECT id, table_name, record_id, action, description, username, created_at " +
            "FROM audit_log WHERE created_at >= ? AND created_at < ? AND tenant_id = ? ");

        List<Object> params = new ArrayList<>();
        params.add(Timestamp.valueOf(from.atStartOfDay()));
        params.add(Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
        params.add(TenantContext.getCurrentTenantId());

        if (tableFilter != null && !tableFilter.isEmpty()) {
            sql.append("AND table_name = ? ");
            params.add(tableFilter);
        }
        if (actionFilter != null && !actionFilter.isEmpty()) {
            sql.append("AND action = ? ");
            params.add(actionFilter);
        }
        if (userFilter != null && !userFilter.isEmpty()) {
            sql.append("AND username = ? ");
            params.add(userFilter);
        }

        sql.append("ORDER BY created_at DESC LIMIT 500");

        List<Map<String, Object>> results = new ArrayList<>();

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", JdbcUtil.safeGetLong(rs, "id"));
                    row.put("table", JdbcUtil.safeGetString(rs, "table_name"));
                    row.put("recordId", JdbcUtil.safeGetInt(rs, "record_id"));
                    row.put("action", JdbcUtil.safeGetString(rs, "action"));
                    row.put("description", JdbcUtil.safeGetString(rs, "description"));
                    row.put("user", JdbcUtil.safeGetString(rs, "username"));
                    row.put("timestamp", JdbcUtil.safeGetLocalDateTime(rs, "created_at"));
                    results.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving audit logs", e);
        }
        return results;
    }

    public List<String> getAuditUsers() {
        String sql = "SELECT DISTINCT username FROM audit_log " +
                "WHERE tenant_id = ? AND username IS NOT NULL AND TRIM(username) <> '' " +
                "ORDER BY username";
        List<String> users = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    users.add(JdbcUtil.safeGetString(rs, "username"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving audit users", e);
        }
        return users;
    }

    /**
     * Get today's audit count (for dashboard)
     */
    public int getTodayAuditCount() {
        String sql = "SELECT COUNT(*) FROM audit_log WHERE created_at >= CURRENT_DATE AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            // Silently return 0
        }
        return 0;
    }

    /**
     * Safely migrates audit_log rows older than 3 years to the archive table.
     * Keeps the primary audit_log table lean and high-performing.
     */
    public void archiveOldData() {
        String insertSql = "INSERT INTO audit_log_archive " +
                "SELECT id, table_name, record_id, action, old_values, new_values, description, " +
                "user_id, username, ip_address, tenant_id, created_at " +
                "FROM audit_log WHERE created_at < CURRENT_TIMESTAMP - INTERVAL '3 years'";
        String deleteSql = "DELETE FROM audit_log WHERE created_at < CURRENT_TIMESTAMP - INTERVAL '3 years'";

        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean prev = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (PreparedStatement insertPs = conn.prepareStatement(insertSql);
                 PreparedStatement deletePs = conn.prepareStatement(deleteSql)) {
                
                int archived = insertPs.executeUpdate();
                if (archived > 0) {
                    deletePs.executeUpdate();
                    logger.info("Successfully archived {} audit log rows older than 3 years.", archived);
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                logger.error("Error during audit log archiving via transaction", e);
            } finally {
                conn.setAutoCommit(prev);
            }
        } catch (SQLException e) {
            logger.error("Connection error during audit log archiving", e);
        }
    }

    /**
     * Performs a deep reconciliation between item master stock and batch-wise stock totals.
     * Logs any discrepancies to the audit log for administrative review.
     * Tally/Marg-grade integrity check.
     */
    public void reconcilePhysicalStock() {
        int tenantId = TenantContext.getCurrentTenantId();
        submitTask(() -> {
            String sql = "SELECT i.id, i.name, i.current_stock AS master_stock, " +
                         "COALESCE(SUM(ib.quantity), 0) AS batch_total " +
                         "FROM item i " +
                         "LEFT JOIN item_batch ib ON i.id = ib.item_id AND i.tenant_id = ib.tenant_id " +
                         "WHERE i.tenant_id = ? AND i.is_active = true " +
                         "GROUP BY i.id, i.name, i.current_stock " +
                         "HAVING i.current_stock <> COALESCE(SUM(ib.quantity), 0)";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        int itemId = rs.getInt("id");
                        String itemName = rs.getString("name");
                        int masterStock = rs.getInt("master_stock");
                        int batchTotal = rs.getInt("batch_total");

                        String desc = String.format("Stock Drift Detected: Item '%s' (ID:%d) has %d in master but %d in batches.",
                                itemName, itemId, masterStock, batchTotal);
                        logger.warn(desc);
                        
                        // Log using existing transaction-safe log method
                        log(conn, "item", itemId, "RECON_DRIFT", desc);
                    }
                }
            } catch (SQLException e) {
                logger.error("Error during physical stock reconciliation: {}", e.getMessage());
            }
        });
    }
}
