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
import java.time.LocalDate;

public class LicenseDAO {
    private static final Logger logger = LoggerFactory.getLogger(LicenseDAO.class);

    /**
     * Get the active license from the database.
     */
    public LicenseInfo getActiveLicense() {
        try (Connection conn = DatabaseUtil.getConnection()) {
            int tenantId = TenantContext.getCurrentTenantId();
            promotePendingLicenseIfDue(conn, tenantId);
            LicenseInfo directHit = loadActiveLicenseForTenant(conn, tenantId);
            if (directHit != null) {
                return directHit;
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

    /**
     * Return a staged renewal without changing the currently active license.
     */
    public LicenseInfo getPendingLicense() {
        String sql = "SELECT * FROM license_info WHERE tenant_id = ? " +
                "AND pending_license_key IS NOT NULL ORDER BY id DESC LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapPendingResultSet(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading pending license renewal", e);
        }
        return null;
    }

    /**
     * Store a validated replacement license for activation after the current
     * license expires. Only one pending renewal is kept; entering another
     * valid key replaces the previous pending key.
     */
    public boolean stagePendingLicense(LicenseInfo license, LocalDate activationDate) {
        String sql = "UPDATE license_info SET pending_license_key=?, pending_pharmacy_name=?, " +
                "pending_activation_date=?, pending_expiry_date=?, pending_hardware_fingerprint=?, " +
                "pending_license_type=?, pending_max_users=?, pending_product_profile=?, pending_created_at=? " +
                "WHERE tenant_id=?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, EncryptionUtil.encrypt(license.getLicenseKey()));
            ps.setString(2, license.getPharmacyName());
            ps.setDate(3, Date.valueOf(activationDate));
            ps.setDate(4, Date.valueOf(license.getExpiryDate()));
            ps.setString(5, license.getHardwareFingerprint());
            ps.setString(6, license.getLicenseType());
            ps.setInt(7, license.getMaxUsers());
            ps.setString(8, license.getProductProfile() != null ? license.getProductProfile().name() : null);
            ps.setTimestamp(9, Timestamp.valueOf(LocalDateTime.now()));
            ps.setInt(10, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            logger.error("Error staging license renewal", e);
            return false;
        }
    }

    private void promotePendingLicenseIfDue(Connection conn, int tenantId) throws SQLException {
        String sql = "UPDATE license_info SET license_key=pending_license_key, " +
                "pharmacy_name=pending_pharmacy_name, activation_date=pending_activation_date, " +
                "expiry_date=pending_expiry_date, hardware_fingerprint=pending_hardware_fingerprint, " +
                "license_type=pending_license_type, max_users=pending_max_users, " +
                "last_validated_at=CURRENT_TIMESTAMP, last_notified_milestone=-1, " +
                "pending_license_key=NULL, pending_pharmacy_name=NULL, pending_activation_date=NULL, " +
                "pending_expiry_date=NULL, pending_hardware_fingerprint=NULL, pending_license_type=NULL, " +
                "pending_max_users=NULL, pending_product_profile=NULL, pending_created_at=NULL " +
                "WHERE tenant_id=? AND expiry_date < CURRENT_DATE " +
                "AND pending_license_key IS NOT NULL AND pending_activation_date <= CURRENT_DATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            int promoted = ps.executeUpdate();
            if (promoted > 0) {
                logger.info("Promoted staged license renewal for tenant {}", tenantId);
            }
        }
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

    private LicenseInfo mapPendingResultSet(ResultSet rs) throws SQLException {
        LicenseInfo info = new LicenseInfo();
        String storedKey = JdbcUtil.safeGetString(rs, "pending_license_key");
        String decryptedKey = EncryptionUtil.decrypt(storedKey);
        info.setLicenseKey(decryptedKey != null ? decryptedKey : storedKey);
        info.setPharmacyName(JdbcUtil.safeGetString(rs, "pending_pharmacy_name"));
        info.setActivationDate(JdbcUtil.safeGetLocalDate(rs, "pending_activation_date"));
        info.setExpiryDate(JdbcUtil.safeGetLocalDate(rs, "pending_expiry_date"));
        info.setHardwareFingerprint(JdbcUtil.safeGetString(rs, "pending_hardware_fingerprint"));
        info.setLicenseType(JdbcUtil.safeGetString(rs, "pending_license_type"));
        info.setMaxUsers(JdbcUtil.safeGetInt(rs, "pending_max_users"));
        String product = JdbcUtil.safeGetString(rs, "pending_product_profile");
        info.setProductProfile(com.saitech.pos.model.ProductProfile.fromStringStrict(product));
        return info;
    }
}
