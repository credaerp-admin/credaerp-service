package com.saitech.pos.dao;

import com.saitech.pos.model.LicenseInfo;
import com.saitech.pos.util.EncryptionUtil;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.time.LocalDateTime;

public class LicenseDAO {
    private static final Logger logger = LoggerFactory.getLogger(LicenseDAO.class);

    /**
     * Get the active license from the database.
     */
    public LicenseInfo getActiveLicense() {
        try (Connection conn = DatabaseUtil.getConnection()) {
            int tenantId = TenantContext.getCurrentTenantId();
            LicenseInfo directHit = loadActiveLicenseForTenant(conn, tenantId);
            if (directHit != null) {
                return directHit;
            }
            
            // FALLBACK: On bootstrap, TenantContext might be 0. 
            // If no license found for tenant_id=0, check if ANY license exists.
            if (tenantId == 0) {
                // Prefer a real tenant if present (avoid tenant 0 if seeded accidentally)
                String fallbackSql = "SELECT * FROM license_info WHERE tenant_id <> 0 ORDER BY id DESC LIMIT 1";
                try (PreparedStatement fps = conn.prepareStatement(fallbackSql);
                     ResultSet frs = fps.executeQuery()) {
                    if (frs.next()) {
                        logger.info("Bootstrap: Found license from fallback (ignoring tenant_id=0)");
                        return mapResultSet(frs);
                    }
                }
            }

            if (SessionManager.isTrainingMode()) {
                int liveTenantId = SessionManager.getBaseTenantId();
                if (liveTenantId != tenantId) {
                    LicenseInfo trainingFallback = loadActiveLicenseForTenant(conn, liveTenantId);
                    if (trainingFallback != null) {
                        logger.info("Training mode fallback: using license from live tenant {}", liveTenantId);
                        return trainingFallback;
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading license info", e);
        }
        return null;
    }

    private LicenseInfo loadActiveLicenseForTenant(Connection conn, int tenantId) throws SQLException {
        String sql = "SELECT * FROM license_info WHERE tenant_id = ? ORDER BY id DESC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSet(rs);
                }
            }
        }
        return null;
    }

    /**
     * Save or update a license.
     */
    public boolean saveLicense(LicenseInfo license) {
        // Delete any existing license and insert new one (only one license active at a time)
        String deleteSql = "DELETE FROM license_info WHERE tenant_id = ?";
        String insertSql = "INSERT INTO license_info (license_key, pharmacy_name, activation_date, " +
                "expiry_date, hardware_fingerprint, license_type, max_users, last_validated_at, tenant_id, last_notified_milestone) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement deletePs = conn.prepareStatement(deleteSql)) {
                    deletePs.setInt(1, TenantContext.getCurrentTenantId());
                    deletePs.executeUpdate();
                }

                try (PreparedStatement ps = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
                    String encryptedKey = EncryptionUtil.encrypt(license.getLicenseKey());
                    ps.setString(1, encryptedKey);
                    ps.setString(2, license.getPharmacyName());
                    ps.setDate(3, license.getActivationDate() != null ?
                            Date.valueOf(license.getActivationDate()) : Date.valueOf(java.time.LocalDate.now()));
                    ps.setDate(4, Date.valueOf(license.getExpiryDate()));
                    ps.setString(5, license.getHardwareFingerprint());
                    ps.setString(6, license.getLicenseType());
                    ps.setInt(7, license.getMaxUsers());
                    ps.setTimestamp(8, Timestamp.valueOf(
                            license.getLastValidatedAt() != null ? license.getLastValidatedAt() : LocalDateTime.now()));
                    ps.setInt(9, TenantContext.getCurrentTenantId());
                    ps.setInt(10, license.getLastNotifiedMilestone());

                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (keys.next()) {
                            license.setId(keys.getInt(1));
                        }
                    }
                }

                conn.commit();
                logger.info("License saved successfully for '{}'", license.getPharmacyName());
                return true;
            } catch (SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException ex) {
                    logger.warn("Rollback failed while saving license", ex);
                }
                logger.error("Error saving license", e);
                return false;
            } finally {
                try {
                    conn.setAutoCommit(previousAutoCommit);
                } catch (SQLException ex) {
                    logger.warn("Could not restore auto-commit after saveLicense", ex);
                }
            }
        } catch (SQLException e) {
            logger.error("Error saving license", e);
            return false;
        }
    }

    /**
     * Update the last_validated_at timestamp (anti-tampering measure).
     */
    public void updateLastValidated(int licenseId) {
        String sql = "UPDATE license_info SET last_validated_at = ? WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now()));
            ps.setInt(2, licenseId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error updating license validation timestamp", e);
        }
    }

    /**
     * Update the last_notified_milestone column.
     */
    public void updateLastNotifiedMilestone(int licenseId, int milestone) {
        String sql = "UPDATE license_info SET last_notified_milestone = ? WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, milestone);
            ps.setInt(2, licenseId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error updating license notification milestone", e);
        }
    }

    private LicenseInfo mapResultSet(ResultSet rs) throws SQLException {
        LicenseInfo info = new LicenseInfo();
        info.setId(JdbcUtil.safeGetInt(rs, "id"));
        
        String storedKey = JdbcUtil.safeGetString(rs, "license_key");
        String decryptedKey = EncryptionUtil.decrypt(storedKey);
        // Fallback: if decryption fails (null), it might be a legacy plaintext key
        info.setLicenseKey(decryptedKey != null ? decryptedKey : storedKey);
        info.setPharmacyName(JdbcUtil.safeGetString(rs, "pharmacy_name"));
        info.setActivationDate(JdbcUtil.safeGetLocalDate(rs, "activation_date"));
        info.setExpiryDate(JdbcUtil.safeGetLocalDate(rs, "expiry_date"));
        info.setHardwareFingerprint(JdbcUtil.safeGetString(rs, "hardware_fingerprint"));
        info.setLicenseType(JdbcUtil.safeGetString(rs, "license_type"));
        info.setMaxUsers(JdbcUtil.safeGetInt(rs, "max_users"));
        info.setLastValidatedAt(JdbcUtil.safeGetLocalDateTime(rs, "last_validated_at"));
        info.setLastNotifiedMilestone(JdbcUtil.safeGetInt(rs, "last_notified_milestone"));
        return info;
    }
}
