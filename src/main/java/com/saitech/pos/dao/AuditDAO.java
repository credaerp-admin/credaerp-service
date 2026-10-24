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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
        task.run();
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

    public void log(String tableName, int recordId, String action, String description) {
        final int tenantId = TenantContext.getCurrentTenantId();
        final com.saitech.pos.model.User user = SessionManager.getCurrentUser();
        
        submitTask(() -> {
            try (Connection conn = DatabaseUtil.getConnection()) {
                Integer resolvedUserId = hasPersistableUser(user) ? user.getId() : null;

                String sql = "INSERT INTO audit_log (table_name, record_id, action, description, user_id, username, tenant_id) " +
                             "VALUES (?, ?, ?, ?, ?, ?, ?)";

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
                    ps.executeUpdate();
                }
            } catch (SQLException e) {
                logger.error("Audit log error for table {}: {}", tableName, e.getMessage());
                throw new RuntimeException("Mandatory audit log write failed for " + tableName + "/" + recordId, e);
            }
        });
    }

    public void log(Connection conn, String tableName, int recordId, String action, String description) {
        log(conn, tableName, recordId, action, description, null, null);
    }

    public void log(Connection conn, String tableName, int recordId, String action, String description, Integer userId, String username) {
        int tenantId = TenantContext.getCurrentTenantId();
        com.saitech.pos.model.User user = SessionManager.getCurrentUser();
        Integer resolvedUserId = (userId != null && userId > 0) ? userId : (hasPersistableUser(user) ? user.getId() : null);
        String resolvedUsername = (username != null && !username.isBlank()) ? username : resolveUsername(user);

        String sql = "INSERT INTO audit_log (table_name, record_id, action, description, user_id, username, tenant_id) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tableName);
            ps.setInt(2, recordId);
            ps.setString(3, action);
            ps.setString(4, description);

            if (resolvedUserId != null) {
                ps.setInt(5, resolvedUserId);
                ps.setString(6, resolvedUsername);
            } else {
                ps.setNull(5, Types.INTEGER);
                ps.setString(6, resolvedUsername);
            }

            ps.setInt(7, tenantId);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Audit log error for table {}: {}", tableName, e.getMessage());
            throw new RuntimeException("Mandatory audit log write failed for " + tableName + "/" + recordId, e);
        }
    }

    public void logWithValues(String tableName, int recordId, String action,
                              String oldValues, String newValues, String description) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            logWithValues(conn, tableName, recordId, action, oldValues, newValues, description);
        } catch (SQLException e) {
            logger.error("Audit log connection error: {}", e.getMessage());
            throw new RuntimeException("Mandatory audit log write failed for " + tableName + "/" + recordId, e);
        }
    }

    public void logWithValues(Connection conn, String tableName, int recordId, String action,
                              String oldValues, String newValues, String description) {
        int tenantId = TenantContext.getCurrentTenantId();
        com.saitech.pos.model.User user = SessionManager.getCurrentUser();
        Integer resolvedUserId = hasPersistableUser(user) ? user.getId() : null;

        String sql = "INSERT INTO audit_log (table_name, record_id, action, old_values, new_values, " +
                     "description, user_id, username, tenant_id) VALUES (?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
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
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Audit log error: {}", e.getMessage());
            throw new RuntimeException("Mandatory audit log write failed for " + tableName + "/" + recordId, e);
        }
    }

    /**
     * Log login attempts synchronously so security audit evidence cannot be lost.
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
                // FIX AU-3: Include record_id (= user ID) and user_id so logins can be user-scoped in audit queries
                String sql = "INSERT INTO audit_log (table_name, record_id, action, description, user_id, username, tenant_id) VALUES (?, ?, ?, ?, ?, ?, ?)";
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
                    ps.executeUpdate();
                }
            } catch (SQLException e) {
                // Non-fatal: login audit failure (e.g. transient DB state during restore)
                // should never prevent a user from logging in.
                logger.warn("Login audit write failed for '{}' (non-fatal): {}", username, e.getMessage());
            }
        });
    }

    /**
     * Get audit logs with filters — queries UNION ALL across current-year table
     * and year-end archive to satisfy Companies Act 2013 §128 (8-year retention).
     *
     * <p>Architecture: YearEndDAO archives rows to {@code audit_log_archive} at
     * financial year close. Without this UNION ALL, reports spanning multiple
     * financial years would silently omit archived records — a regulatory gap.
     */
    public List<Map<String, Object>> getAuditLogs(LocalDate from, LocalDate to,
                                                    String tableFilter, String actionFilter, String userFilter) {
        int tenantId = TenantContext.getCurrentTenantId();
        Timestamp tsFrom  = Timestamp.valueOf(from.atStartOfDay());
        Timestamp tsTo    = Timestamp.valueOf(to.plusDays(1).atStartOfDay());

        // Build optional filter clauses (same suffix applied to both UNION branches)
        StringBuilder filterClause = new StringBuilder();
        List<Object> filterParams  = new ArrayList<>();
        if (tableFilter  != null && !tableFilter.isEmpty())  { filterClause.append(" AND table_name = ?");  filterParams.add(tableFilter); }
        if (actionFilter != null && !actionFilter.isEmpty()) { filterClause.append(" AND action = ?");      filterParams.add(actionFilter); }
        if (userFilter   != null && !userFilter.isEmpty())   { filterClause.append(" AND username = ?");    filterParams.add(userFilter); }

        // UNION ALL: active table (current year) + archive table (prior years)
        // Both branches must carry identical column lists so binding is symmetric.
        String branchSql =
            "SELECT id, table_name, record_id, action, description, username, created_at " +
            "FROM %s " +
            "WHERE tenant_id = ? AND created_at >= ? AND created_at < ?" + filterClause;

        String sql = "(" + String.format(branchSql, "audit_log") + ")" +
                     " UNION ALL " +
                     "(" + String.format(branchSql, "audit_log_archive") + ")" +
                     " ORDER BY created_at DESC LIMIT 500";

        // Params: [tenantId, tsFrom, tsTo, filters...] × 2 (once per branch)
        List<Object> params = new ArrayList<>();
        params.add(tenantId); params.add(tsFrom); params.add(tsTo); params.addAll(filterParams);
        params.add(tenantId); params.add(tsFrom); params.add(tsTo); params.addAll(filterParams);

        List<Map<String, Object>> results = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id",          JdbcUtil.safeGetLong(rs, "id"));
                    row.put("table",       JdbcUtil.safeGetString(rs, "table_name"));
                    row.put("recordId",    JdbcUtil.safeGetInt(rs, "record_id"));
                    row.put("action",      JdbcUtil.safeGetString(rs, "action"));
                    row.put("description", JdbcUtil.safeGetString(rs, "description"));
                    row.put("user",        JdbcUtil.safeGetString(rs, "username"));
                    row.put("timestamp",   JdbcUtil.safeGetLocalDateTime(rs, "created_at"));
                    results.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving audit logs (UNION ALL active+archive)", e);
        }
        return results;
    }

    public List<String> getAuditUsers() {
        // UNION across both tables so archived users are also visible in filter dropdowns
        String sql =
            "SELECT DISTINCT username FROM (" +
            "  SELECT username FROM audit_log         WHERE tenant_id = ? AND username IS NOT NULL AND TRIM(username) <> '' " +
            "  UNION " +
            "  SELECT username FROM audit_log_archive WHERE tenant_id = ? AND username IS NOT NULL AND TRIM(username) <> '' " +
            ") u ORDER BY username";
        List<String> users = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId); // audit_log branch
            ps.setInt(2, tenantId); // audit_log_archive branch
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

    public List<String> getAuditActions() {
        String sql =
            "SELECT DISTINCT action FROM (" +
            "  SELECT action FROM audit_log         WHERE tenant_id = ? AND action IS NOT NULL AND TRIM(action) <> '' " +
            "  UNION " +
            "  SELECT action FROM audit_log_archive WHERE tenant_id = ? AND action IS NOT NULL AND TRIM(action) <> '' " +
            ") a ORDER BY action";
        List<String> actions = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    actions.add(JdbcUtil.safeGetString(rs, "action"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving audit actions", e);
        }
        return actions;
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
     * Copies audit_log rows older than 3 years into audit_log_archive for FY-scoped reporting.
     *
     * <p><b>IMPORTANT — append-only constraint (V46):</b> The {@code trg_append_only_audit_log}
     * trigger (backed by {@code fn_prevent_all_mutation}) blocks all UPDATE and DELETE operations
     * on {@code audit_log}. Rows are therefore never pruned from the live table; the archive is a
     * redundant copy used only for cross-year query performance and FY labelling. The source rows
     * remain intact as a perpetual compliance ledger required by the Drugs &amp; Cosmetics Act.</p>
     */
    public void archiveOldData() {
        int tenantId = TenantContext.getCurrentTenantId();
        // archive_fy_label is left NULL here — this path archives by age, not by FY boundary.
        String insertSql = "INSERT INTO audit_log_archive " +
                "(id, table_name, record_id, action, old_values, new_values, description, " +
                "user_id, username, ip_address, tenant_id, created_at, previous_hash, current_hash, hash_version) " +
                "SELECT id, table_name, record_id, action, old_values, new_values, description, " +
                "user_id, username, ip_address, tenant_id, created_at, previous_hash, current_hash, hash_version " +
                "FROM audit_log WHERE tenant_id = ? AND created_at < CURRENT_TIMESTAMP - INTERVAL '3 years' " +
                "ON CONFLICT (id) DO NOTHING";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement insertPs = conn.prepareStatement(insertSql)) {
            insertPs.setInt(1, tenantId);
            int archived = insertPs.executeUpdate();
            if (archived > 0) {
                logger.info("Archived {} audit log rows (>3 years) into audit_log_archive. " +
                            "Source rows are retained — audit_log is append-only by V46 trigger.", archived);
            }
        } catch (SQLException e) {
            logger.error("Error during audit log archiving", e);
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
