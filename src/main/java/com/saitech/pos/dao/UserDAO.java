package com.saitech.pos.dao;

import com.saitech.pos.model.User;
import com.saitech.pos.util.CredentialPolicy;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.spec.KeySpec;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.SecureRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class UserDAO {
    private static final Logger logger = LoggerFactory.getLogger(UserDAO.class);

    // ========== AUTHENTICATION METHODS ==========

    public User authenticate(String username, String password) {
        logger.info("AUTH LOGIN_ATTEMPT user={}", username);

        String sql = "SELECT u.id, u.username, u.password_hash, u.full_name, r.name as role, u.is_active, u.created_at, u.tenant_id, "
                + "u.failed_attempts, u.locked_until, u.password_changed_at, u.session_version "
                + "FROM app_user u " +
                "LEFT JOIN role r ON u.role_id = r.id " +
                "WHERE u.username = ? AND u.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setInt(2, TenantContext.getCurrentTenantId());

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    if (!rs.getBoolean("is_active")) {
                        logger.warn("AUTH LOGIN_FAILED user={} reason=inactive", username);
                        return null;
                    }

                    Timestamp lockedUntil = rs.getTimestamp("locked_until");
                    if (lockedUntil != null && lockedUntil.after(new Timestamp(System.currentTimeMillis()))) {
                        logger.warn("AUTH LOGIN_BLOCKED user={} reason=account_locked_until_{}", username, lockedUntil);
                        return null;
                    }

                    int userId = rs.getInt("id");
                    String storedHash = rs.getString("password_hash");
                    boolean isAuthenticated = false;
                    boolean needsUpgrade = false;

                    // Check if it's the new PBKDF2 format (iterations:saltBase64:hashBase64)
                    if (storedHash != null && storedHash.contains(":")) {
                        isAuthenticated = verifyPBKDF2Password(password, storedHash);
                    } else {
                        // Fallback to legacy SHA-256 validation
                        String legacyHash = hashLegacySHA256(password);
                        if (legacyHash.equals(storedHash)) {
                            isAuthenticated = true;
                            needsUpgrade = true;
                        }
                    }

                    if (isAuthenticated) {
                        logger.info("AUTH LOGIN_SUCCESS user={}", username);
                        User user = mapResultSetToUser(rs);

                        // Transparently upgrade legacy passwords to PBKDF2 upon successful login
                        if (needsUpgrade) {
                            logger.info("AUTH HASH_UPGRADE user={}", username);
                            upgradeUserPassword(conn, user.getId(), password);
                        }
                        resetFailedAttempts(conn, userId);

                        // FIX S-2: Check password expiry (90-day rotation policy)
                        java.sql.Timestamp pwChangedAt = rs.getTimestamp("password_changed_at");
                        if (pwChangedAt != null) {
                            long daysSinceChange = java.time.Duration.between(
                                pwChangedAt.toLocalDateTime(), java.time.LocalDateTime.now()).toDays();
                            if (daysSinceChange > 90) {
                                user.setPasswordExpired(true);
                                logger.warn("AUTH PASSWORD_EXPIRED user={} days_since_change={}", username, daysSinceChange);
                            }
                        }

                        return user;
                    } else {
                        logger.warn("AUTH LOGIN_FAILED user={} reason=bad_credentials", username);
                        incrementFailedAttempts(conn, rs.getInt("id"));
                    }
                } else {
                    logger.warn("AUTH LOGIN_FAILED user={} reason=not_found", username);
                }
            }
        } catch (SQLException e) {
            logger.error("DB QUERY_FAILED operation=AUTHENTICATE user={} error=\"{}\"", username, e.getMessage(), e);
        }
        return null;
    }
    
    private void upgradeUserPassword(Connection conn, int userId, String rawPassword) {
        String sql = "UPDATE app_user SET password_hash = ? WHERE id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, hashPassword(rawPassword));
            ps.setInt(2, userId);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Failed to upgrade legacy password for user ID: {}", userId, e);
        }
    }

    private void incrementFailedAttempts(Connection conn, int userId) {
        String sql = "UPDATE app_user SET failed_attempts = failed_attempts + 1, " +
                     "locked_until = CASE WHEN failed_attempts + 1 >= 5 THEN CURRENT_TIMESTAMP + INTERVAL '15 minutes' ELSE NULL END " +
                     "WHERE id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Failed to increment failed attempts for user ID: {}", userId, e);
        }
    }

    private void resetFailedAttempts(Connection conn, int userId) {
        String sql = "UPDATE app_user SET failed_attempts = 0, locked_until = NULL WHERE id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Failed to reset failed attempts for user ID: {}", userId, e);
        }
    }

    // ========== USER MANAGEMENT METHODS ==========

    public List<User> getAllUsers() {
        List<User> users = new ArrayList<>();
        String sql = "SELECT u.id, u.username, u.password_hash, u.full_name, r.name as role, u.is_active, u.created_at, u.tenant_id, u.session_version "
                +
                "FROM app_user u " +
                "LEFT JOIN role r ON u.role_id = r.id " +
                "WHERE u.tenant_id = ? " +
                "ORDER BY u.id";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {

                while (rs.next()) {
                    users.add(mapResultSetToUser(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in UserDAO.getAllUsers", e);
        }
        return users;
    }

    public boolean hasAnyUsers() {
        String sql = "SELECT 1 FROM app_user WHERE tenant_id = ? LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            logger.error("Database error in UserDAO.hasAnyUsers", e);
        }
        return false;
    }

    public User getUserById(int id) {
        String sql = "SELECT u.id, u.username, u.password_hash, u.full_name, r.name as role, u.is_active, u.created_at, u.tenant_id, u.session_version "
                +
                "FROM app_user u " +
                "LEFT JOIN role r ON u.role_id = r.id " +
                "WHERE u.id = ? AND u.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToUser(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in UserDAO.getUserById for id: {}", id, e);
        }
        return null;
    }

    public User getUserByUsername(String username) {
        String sql = "SELECT u.id, u.username, u.password_hash, u.full_name, r.name as role, u.is_active, u.created_at, u.tenant_id, u.session_version "
                +
                "FROM app_user u " +
                "LEFT JOIN role r ON u.role_id = r.id " +
                "WHERE u.username = ? AND u.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToUser(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in UserDAO.getUserByUsername for username: {}", username, e);
        }
        return null;
    }

    public boolean saveUser(User user) {
        if (user.getId() == 0) {
            return insertUser(user);
        } else {
            return updateUser(user, null);
        }
    }

    private boolean insertUser(User user) {
        CredentialPolicy.ValidationResult usernameValidation =
                CredentialPolicy.validateUsername(user.getUsername());
        if (!usernameValidation.isValid()) {
            logger.warn("AUTH POLICY_REJECTED action=insert reason=\"{}\"", usernameValidation.getMessage());
            return false;
        }
        CredentialPolicy.ValidationResult passwordValidation =
                CredentialPolicy.validatePassword(user.getPassword(), user.getUsername(), user.getFullName());
        if (!passwordValidation.isValid()) {
            logger.warn("AUTH POLICY_REJECTED action=insert user={} reason=\"{}\"",
                    user.getUsername(), passwordValidation.getMessage());
            return false;
        }

        String sql = "INSERT INTO app_user (username, password_hash, full_name, role_id, is_active, tenant_id) " +
                "VALUES (?, ?, ?, (SELECT id FROM role WHERE name = ? LIMIT 1), ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, user.getUsername());
            ps.setString(2, hashPassword(user.getPassword()));
            ps.setString(3, user.getFullName());
            ps.setString(4, user.getRole());
            ps.setBoolean(5, user.isActive());
            ps.setInt(6, TenantContext.getCurrentTenantId());

            int affected = ps.executeUpdate();
            if (affected > 0) {
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) {
                        user.setId(keys.getInt(1));
                    }
                }
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error in UserDAO.insertUser for user: {}", user.getUsername(), e);
        }
        return false;
    }

    public boolean updateUser(User user) {
        return updateUser(user, null);
    }

    public boolean updateUser(User user, String rawPassword) {
        CredentialPolicy.ValidationResult usernameValidation =
                CredentialPolicy.validateUsername(user.getUsername());
        if (!usernameValidation.isValid()) {
            logger.warn("Rejected user update for id {} because username policy validation failed: {}",
                    user.getId(), usernameValidation.getMessage());
            return false;
        }
        boolean updatePassword = rawPassword != null && !rawPassword.trim().isEmpty();
        if (updatePassword) {
            CredentialPolicy.ValidationResult passwordValidation =
                    CredentialPolicy.validatePassword(rawPassword.trim(), user.getUsername(), user.getFullName());
            if (!passwordValidation.isValid()) {
                logger.warn("Rejected password update for user id {} because password policy validation failed: {}",
                        user.getId(), passwordValidation.getMessage());
                return false;
            }
        }
        String sql = "UPDATE app_user SET username = ?, full_name = ?, role_id = (SELECT id FROM role WHERE name = ? LIMIT 1), is_active = ?"
                + (updatePassword ? ", password_hash = ?, password_changed_at = CURRENT_TIMESTAMP, session_version = session_version + 1" : "")
                + " WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, user.getUsername());
            ps.setString(2, user.getFullName());
            ps.setString(3, user.getRole());
            ps.setBoolean(4, user.isActive());
            int parameterIndex = 5;
            if (updatePassword) {
                ps.setString(parameterIndex++, hashPassword(rawPassword.trim()));
            }
            ps.setInt(parameterIndex++, user.getId());
            ps.setInt(parameterIndex, TenantContext.getCurrentTenantId());

            int affected = ps.executeUpdate();
            if (affected > 0) {
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error in UserDAO.updateUser for user id: {}", user.getId(), e);
        }
        return false;
    }

    public boolean resetPassword(int userId, String newPassword) {
        User user = getUserById(userId);
        if (user == null) {
            logger.warn("Rejected password reset because user {} was not found in current tenant", userId);
            return false;
        }
        CredentialPolicy.ValidationResult passwordValidation =
                CredentialPolicy.validatePassword(newPassword, user.getUsername(), user.getFullName());
        if (!passwordValidation.isValid()) {
            logger.warn("Rejected password reset for user id {} because password policy validation failed: {}",
                    userId, passwordValidation.getMessage());
            return false;
        }

        String sql = "UPDATE app_user SET password_hash = ?, password_changed_at = CURRENT_TIMESTAMP, session_version = session_version + 1 WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, hashPassword(newPassword));
            ps.setInt(2, userId);
            ps.setInt(3, TenantContext.getCurrentTenantId());

            int affected = ps.executeUpdate();
            if (affected > 0) {
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error in UserDAO.resetPassword for user id: {}", userId, e);
        }
        return false;
    }

    public boolean deleteUser(int id) {
        String sql = "DELETE FROM app_user WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            int affected = ps.executeUpdate();
            if (affected > 0) {
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error in UserDAO.deleteUser for id: {}", id, e);
        }
        return false;
    }

    public boolean deactivateUser(int id) {
        String sql = "UPDATE app_user SET is_active = false WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            int affected = ps.executeUpdate();
            if (affected > 0) {
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error in UserDAO.deactivateUser for id: {}", id, e);
        }
        return false;
    }

    public boolean activateUser(int id) {
        String sql = "UPDATE app_user SET is_active = true WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            int affected = ps.executeUpdate();
            if (affected > 0) {
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error in UserDAO.activateUser for id: {}", id, e);
        }
        return false;
    }

    // ========== HELPER METHODS ==========

    // Iterations for PBKDF2 (should be high enough to deter brute force)
    private static final int ITERATIONS = 100000;
    private static final int KEY_LENGTH = 256;

    private String hashPassword(String password) {
        try {
            // Generate a secure random salt
            SecureRandom random = new SecureRandom();
            byte[] saltBytes = new byte[16];
            random.nextBytes(saltBytes);

            // Hash the password
            KeySpec spec = new PBEKeySpec(password.toCharArray(), saltBytes, ITERATIONS, KEY_LENGTH);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] hashBytes = factory.generateSecret(spec).getEncoded();

            // Store format: iterations:saltBase64:hashBase64
            String saltBase64 = Base64.getEncoder().encodeToString(saltBytes);
            String hashBase64 = Base64.getEncoder().encodeToString(hashBytes);

            return ITERATIONS + ":" + saltBase64 + ":" + hashBase64;
        } catch (Exception e) {
            logger.error("Error hashing password with PBKDF2", e);
            throw new RuntimeException("Error hashing password", e);
        }
    }

    private boolean verifyPBKDF2Password(String enteredPassword, String storedHash) {
        try {
            String[] parts = storedHash.split(":");
            if (parts.length != 3) return false;

            int iterations = Integer.parseInt(parts[0]);
            byte[] salt = Base64.getDecoder().decode(parts[1]);
            byte[] expectedHash = Base64.getDecoder().decode(parts[2]);

            KeySpec spec = new PBEKeySpec(enteredPassword.toCharArray(), salt, iterations, KEY_LENGTH);
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] hashBytes = factory.generateSecret(spec).getEncoded();
            return MessageDigest.isEqual(hashBytes, expectedHash);
        } catch (Exception e) {
            logger.error("Error verifying PBKDF2 password", e);
            return false;
        }
    }

    private String hashLegacySHA256(String password) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(password.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1)
                    hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (NoSuchAlgorithmException e) {
            logger.error("Error hashing password with legacy algorithm", e);
            throw new RuntimeException("Error hashing password", e);
        }
    }

    private User mapResultSetToUser(ResultSet rs) throws SQLException {
        User user = new User();
        user.setId(rs.getInt("id"));
        user.setUsername(rs.getString("username"));
        user.setPassword(null);
        user.setFullName(rs.getString("full_name"));
        user.setRole(rs.getString("role"));
        user.setActive(rs.getBoolean("is_active"));
        user.setCreatedAt(rs.getString("created_at"));
        user.setTenantId(rs.getInt("tenant_id"));
        user.setSessionVersion(rs.getInt("session_version"));
        return user;
    }

    // Initialize default roles if they don't exist
    public void initializeRoles() {
        String insertSql = "INSERT INTO role (name, description, tenant_id) VALUES (?, ?, ?) " +
                "ON CONFLICT (name, tenant_id) DO NOTHING";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement insertStmt = conn.prepareStatement(insertSql)) {
            insertRole(insertStmt, "ADMIN", "Administrator with full access");
            insertRole(insertStmt, "MANAGER", "Manager with elevated privileges");
            insertRole(insertStmt, "PHARMACIST", "Licensed pharmacist with dispensing and inventory access");
            insertRole(insertStmt, "CASHIER", "Cashier with basic POS access");
            insertRole(insertStmt, "STAFF", "Legacy staff role with limited sales and inventory access");
        } catch (SQLException e) {
            logger.error("Failed to initialize roles", e);
        }
    }

    private void insertRole(PreparedStatement insertStmt, String roleName, String description) throws SQLException {
        insertStmt.setString(1, roleName);
        insertStmt.setString(2, description);
        insertStmt.setInt(3, TenantContext.getCurrentTenantId());
        insertStmt.executeUpdate();
    }
}
