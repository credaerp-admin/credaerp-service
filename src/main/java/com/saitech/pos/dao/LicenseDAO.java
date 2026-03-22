package com.saitech.pos.dao;

import com.saitech.pos.model.LicenseInfo;
import com.saitech.pos.util.DatabaseUtil;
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
                String fallbackSql = "SELECT * FROM license_info ORDER BY id DESC LIMIT 1";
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
                "expiry_date, hardware_fingerprint, license_type, max_users, last_validated_at, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);

            try (PreparedStatement deletePs = conn.prepareStatement(deleteSql)) {
                deletePs.setInt(1, TenantContext.getCurrentTenantId());
                deletePs.executeUpdate();
            }

            try (PreparedStatement ps = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, license.getLicenseKey());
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

                ps.executeUpdate();
                ResultSet keys = ps.getGeneratedKeys();
                if (keys.next()) {
                    license.setId(keys.getInt(1));
                }
            }

            conn.commit();
            logger.info("License saved successfully for '{}'", license.getPharmacyName());
            return true;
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

    private LicenseInfo mapResultSet(ResultSet rs) throws SQLException {
        LicenseInfo info = new LicenseInfo();
        info.setId(rs.getInt("id"));
        info.setLicenseKey(rs.getString("license_key"));
        info.setPharmacyName(rs.getString("pharmacy_name"));
        info.setActivationDate(rs.getDate("activation_date") != null ? 
            rs.getDate("activation_date").toLocalDate() : null);
        info.setExpiryDate(rs.getDate("expiry_date") != null ? 
            rs.getDate("expiry_date").toLocalDate() : null);
        info.setHardwareFingerprint(rs.getString("hardware_fingerprint"));
        info.setLicenseType(rs.getString("license_type"));
        info.setMaxUsers(rs.getInt("max_users"));
        info.setLastValidatedAt(rs.getTimestamp("last_validated_at") != null ? 
            rs.getTimestamp("last_validated_at").toLocalDateTime() : null);
        return info;
    }
}
