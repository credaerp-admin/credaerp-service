package com.saitech.pos.dao;

import com.saitech.pos.model.BusinessProfile;
import com.saitech.pos.model.BusinessVertical;
import com.saitech.pos.model.ProductProfile;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * DAO for the business_profile table.
 * Each tenant has exactly one business profile, created during first-boot setup.
 */
public class BusinessProfileDAO {
    private static final Logger logger = LoggerFactory.getLogger(BusinessProfileDAO.class);

    /**
     * Get the business profile for the current tenant.
     * Returns a default PHARMACY profile if none exists (backward compatibility).
     */
    public BusinessProfile getProfile() {
        String sql = "SELECT id, vertical, product_key, business_name, tagline, icon_emoji, created_at "
                + "FROM business_profile WHERE tenant_id = ? LIMIT 1";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRow(rs);
                }
            }
        } catch (SQLException e) {
            // Table might not exist yet during first migration; that's fine
            logger.debug("Could not load business profile (table may not exist yet): {}", e.getMessage());
        }

        // Default: backward-compatible pharmacy profile
        BusinessProfile defaultProfile = new BusinessProfile();
        defaultProfile.setVertical(BusinessVertical.PHARMACY);
        defaultProfile.setProductProfile(ProductProfile.CREDERP);
        defaultProfile.setBusinessName("CredaERP Pharmacy");
        defaultProfile.setIconEmoji("💊");
        return defaultProfile;
    }

    /**
     * Save or update the business profile for the current tenant.
     */
    public boolean save(BusinessProfile profile) {
        if (profile.getId() > 0) {
            return update(profile);
        }
        return insert(profile);
    }

    private boolean insert(BusinessProfile profile) {
        String sql = "INSERT INTO business_profile (vertical, product_key, business_name, tagline, icon_emoji, tenant_id) "
                + "VALUES (?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, profile.getVertical().name());
            ps.setString(2, profile.getProductProfile().name());
            ps.setString(3, profile.getBusinessName());
            ps.setString(4, profile.getTagline());
            ps.setString(5, profile.getEffectiveIcon());
            ps.setInt(6, TenantContext.getCurrentTenantId());
            int affected = ps.executeUpdate();
            if (affected > 0) {
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) {
                        profile.setId(keys.getInt(1));
                    }
                }
                return true;
            }
        } catch (SQLException e) {
            logger.error("Error inserting business profile: {}", e.getMessage(), e);
        }
        return false;
    }

    private boolean update(BusinessProfile profile) {
        String sql = "UPDATE business_profile SET vertical = ?, product_key = ?, business_name = ?, tagline = ?, icon_emoji = ? "
                + "WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, profile.getVertical().name());
            ps.setString(2, profile.getProductProfile().name());
            ps.setString(3, profile.getBusinessName());
            ps.setString(4, profile.getTagline());
            ps.setString(5, profile.getEffectiveIcon());
            ps.setInt(6, profile.getId());
            ps.setInt(7, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Error updating business profile: {}", e.getMessage(), e);
        }
        return false;
    }

    /**
     * Check if a business profile exists for the current tenant.
     */
    public boolean hasProfile() {
        String sql = "SELECT 1 FROM business_profile WHERE tenant_id = ? LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            logger.debug("Could not check business profile existence: {}", e.getMessage());
        }
        return false;
    }

    private BusinessProfile mapRow(ResultSet rs) throws SQLException {
        BusinessProfile bp = new BusinessProfile();
        bp.setId(rs.getInt("id"));
        bp.setVertical(BusinessVertical.fromString(rs.getString("vertical")));
        bp.setProductProfile(ProductProfile.fromString(rs.getString("product_key")));
        bp.setBusinessName(rs.getString("business_name"));
        bp.setTagline(rs.getString("tagline"));
        bp.setIconEmoji(rs.getString("icon_emoji"));
        bp.setCreatedAt(rs.getString("created_at"));
        return bp;
    }
}
