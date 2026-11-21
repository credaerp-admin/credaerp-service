package com.saitech.pos.dao;

import com.saitech.pos.model.RoleEntry;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Data-access object for the {@code role} and {@code role_permissions} tables.
 *
 * <p>All methods are tenant-scoped via {@link TenantContext}.
 */
public class RoleDAO {

    private static final Logger logger = LoggerFactory.getLogger(RoleDAO.class);

    // ── Read ──────────────────────────────────────────────────────────────────

    /**
     * Returns all roles for the current tenant, each with its permission set populated.
     */
    public List<RoleEntry> getAllRoles() {
        int tenantId = TenantContext.getCurrentTenantId();
        List<RoleEntry> roles = new ArrayList<>();

        String sql = "SELECT r.id, r.name, r.description, r.is_system, r.tenant_id " +
                     "FROM role r WHERE r.tenant_id = ? ORDER BY r.is_system DESC, r.name";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    RoleEntry entry = mapRow(rs);
                    entry.setPermissions(loadPermissions(conn, entry.getId(), tenantId));
                    roles.add(entry);
                }
            }
        } catch (SQLException e) {
            logger.error("DB error in RoleDAO.getAllRoles", e);
        }
        return roles;
    }

    /**
     * Returns the set of permission keys granted to the named role in the current tenant.
     * Used by SessionManager to cache permissions at login time.
     */
    public Set<String> getPermissionsForRole(String roleName, int tenantId) {
        Set<String> perms = new HashSet<>();
        String sql = "SELECT rp.permission_key " +
                     "FROM role_permissions rp " +
                     "JOIN role r ON r.id = rp.role_id " +
                     "WHERE r.name = ? AND rp.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, roleName);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    perms.add(rs.getString("permission_key"));
                }
            }
        } catch (SQLException e) {
            logger.error("DB error in RoleDAO.getPermissionsForRole role={}", roleName, e);
        }
        return perms;
    }

    // ── Write ─────────────────────────────────────────────────────────────────

    /**
     * Creates a new custom role. Returns the generated id, or -1 on failure.
     */
    public int createRole(String name, String description) {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "INSERT INTO role (name, description, tenant_id, is_system) " +
                     "VALUES (?, ?, ?, false) RETURNING id";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name.trim().toUpperCase());
            ps.setString(2, description != null ? description.trim() : "");
            ps.setInt(3, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int newId = rs.getInt(1);
                    logger.info("ROLE CREATED name={} tenant={}", name, tenantId);
                    return newId;
                }
            }
        } catch (SQLException e) {
            logger.error("DB error in RoleDAO.createRole name={}", name, e);
        }
        return -1;
    }

    /**
     * Updates the name and description of a non-system role.
     * Returns false if the role is a system role or not found.
     */
    public boolean updateRoleMeta(int roleId, String newName, String description) {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "UPDATE role SET name = ?, description = ? " +
                     "WHERE id = ? AND tenant_id = ? AND is_system = false";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, newName.trim().toUpperCase());
            ps.setString(2, description != null ? description.trim() : "");
            ps.setInt(3, roleId);
            ps.setInt(4, tenantId);
            int affected = ps.executeUpdate();
            if (affected > 0) {
                logger.info("ROLE UPDATED id={} name={}", roleId, newName);
                return true;
            }
        } catch (SQLException e) {
            logger.error("DB error in RoleDAO.updateRoleMeta id={}", roleId, e);
        }
        return false;
    }

    /**
     * Atomically replaces the full permission set for a role.
     * Works for both system and custom roles (admin can reconfigure system roles too).
     *
     * @return true on success
     */
    public boolean setPermissions(int roleId, Set<String> permissionKeys) {
        int tenantId = TenantContext.getCurrentTenantId();
        String deleteSql = "DELETE FROM role_permissions WHERE role_id = ? AND tenant_id = ?";
        String insertSql = "INSERT INTO role_permissions (role_id, permission_key, tenant_id) VALUES (?, ?, ?) " +
                           "ON CONFLICT (role_id, permission_key, tenant_id) DO NOTHING";

        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Delete existing
                try (PreparedStatement del = conn.prepareStatement(deleteSql)) {
                    del.setInt(1, roleId);
                    del.setInt(2, tenantId);
                    del.executeUpdate();
                }

                // Insert new set
                try (PreparedStatement ins = conn.prepareStatement(insertSql)) {
                    for (String key : permissionKeys) {
                        ins.setInt(1, roleId);
                        ins.setString(2, key);
                        ins.setInt(3, tenantId);
                        ins.addBatch();
                    }
                    ins.executeBatch();
                }

                conn.commit();
                logger.info("ROLE PERMISSIONS UPDATED role_id={} count={}", roleId, permissionKeys.size());
                return true;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("DB error in RoleDAO.setPermissions role_id={}", roleId, e);
        }
        return false;
    }

    /**
     * Deletes a custom role. Refuses if:
     * <ul>
     *   <li>The role is a system role (is_system = true)</li>
     *   <li>Any user is currently assigned to this role</li>
     * </ul>
     *
     * @return {@code DeleteResult} describing the outcome
     */
    public DeleteResult deleteRole(int roleId) {
        int tenantId = TenantContext.getCurrentTenantId();

        // Guard: system role?
        try (Connection conn = DatabaseUtil.getConnection()) {
            String checkSystem = "SELECT is_system FROM role WHERE id = ? AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(checkSystem)) {
                ps.setInt(1, roleId);
                ps.setInt(2, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return DeleteResult.NOT_FOUND;
                    if (rs.getBoolean("is_system")) return DeleteResult.SYSTEM_ROLE;
                }
            }

            // Guard: users assigned?
            String checkUsers = "SELECT COUNT(*) FROM app_user WHERE role_id = ? AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(checkUsers)) {
                ps.setInt(1, roleId);
                ps.setInt(2, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) return DeleteResult.HAS_USERS;
                }
            }

            // Safe to delete (cascade removes role_permissions rows)
            String deleteSql = "DELETE FROM role WHERE id = ? AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(deleteSql)) {
                ps.setInt(1, roleId);
                ps.setInt(2, tenantId);
                int affected = ps.executeUpdate();
                if (affected > 0) {
                    logger.info("ROLE DELETED id={} tenant={}", roleId, tenantId);
                    return DeleteResult.OK;
                }
            }
        } catch (SQLException e) {
            logger.error("DB error in RoleDAO.deleteRole id={}", roleId, e);
        }
        return DeleteResult.ERROR;
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private Set<String> loadPermissions(Connection conn, int roleId, int tenantId) throws SQLException {
        Set<String> perms = new HashSet<>();
        String sql = "SELECT permission_key FROM role_permissions WHERE role_id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, roleId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) perms.add(rs.getString("permission_key"));
            }
        }
        return perms;
    }

    private RoleEntry mapRow(ResultSet rs) throws SQLException {
        return new RoleEntry(
                rs.getInt("id"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getBoolean("is_system"),
                rs.getInt("tenant_id")
        );
    }

    // ── Delete outcome enum ───────────────────────────────────────────────────

    public enum DeleteResult {
        OK,
        NOT_FOUND,
        SYSTEM_ROLE,
        HAS_USERS,
        ERROR;

        public String toUserMessage() {
            return switch (this) {
                case OK        -> "Role deleted successfully.";
                case NOT_FOUND -> "Role not found.";
                case SYSTEM_ROLE -> "Built-in system roles cannot be deleted.";
                case HAS_USERS -> "Cannot delete this role — users are still assigned to it. Reassign them first.";
                case ERROR     -> "An unexpected error occurred while deleting the role.";
            };
        }
    }
}
