package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Tenant-specific settings for advance order lifecycle automation. */
public class AdvanceOrderSettingsDAO {
    private static final Logger logger = LoggerFactory.getLogger(AdvanceOrderSettingsDAO.class);
    public static final int DEFAULT_AUTO_CANCEL_UNPAID_DAYS = 5;

    public int getAutoCancelUnpaidDays() {
        String sql = "SELECT auto_cancel_unpaid_days FROM tenant_advance_order_settings WHERE tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return normalizeAutoCancelUnpaidDays(rs.getInt(1));
                }
            }
        } catch (SQLException e) {
            logger.error("Unable to load advance order settings", e);
        }
        return DEFAULT_AUTO_CANCEL_UNPAID_DAYS;
    }

    public boolean saveAutoCancelUnpaidDays(int days) {
        String sql = "INSERT INTO tenant_advance_order_settings (tenant_id, auto_cancel_unpaid_days, updated_at) " +
                "VALUES (?, ?, CURRENT_TIMESTAMP) " +
                "ON CONFLICT (tenant_id) DO UPDATE SET auto_cancel_unpaid_days = EXCLUDED.auto_cancel_unpaid_days, " +
                "updated_at = CURRENT_TIMESTAMP";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setInt(2, normalizeAutoCancelUnpaidDays(days));
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Unable to save advance order settings", e);
            return false;
        }
    }

    static int normalizeAutoCancelUnpaidDays(int days) {
        return Math.max(1, Math.min(days, 3650));
    }
}
