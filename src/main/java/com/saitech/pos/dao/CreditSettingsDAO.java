package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Tenant-specific settings for customer credit collection. */
public class CreditSettingsDAO {
    private static final Logger logger = LoggerFactory.getLogger(CreditSettingsDAO.class);
    public static final int DEFAULT_OVERDUE_DAYS = 5;

    public int getOverdueDays() {
        String sql = "SELECT overdue_days FROM tenant_credit_settings WHERE tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return normalize(rs.getInt(1));
            }
        } catch (SQLException e) {
            logger.error("Unable to load customer credit settings", e);
        }
        return DEFAULT_OVERDUE_DAYS;
    }

    public boolean saveOverdueDays(int days) {
        String sql = "INSERT INTO tenant_credit_settings (tenant_id, overdue_days, updated_at) VALUES (?, ?, CURRENT_TIMESTAMP) "
                + "ON CONFLICT (tenant_id) DO UPDATE SET overdue_days = EXCLUDED.overdue_days, updated_at = CURRENT_TIMESTAMP";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setInt(2, normalize(days));
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Unable to save customer credit settings", e);
            return false;
        }
    }

    private int normalize(int days) {
        return Math.max(1, Math.min(days, 3650));
    }
}
