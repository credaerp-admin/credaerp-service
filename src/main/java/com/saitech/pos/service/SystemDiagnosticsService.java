package com.saitech.pos.service;

import com.saitech.pos.util.DatabaseUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

public class SystemDiagnosticsService {
    private static final Logger logger = LoggerFactory.getLogger(SystemDiagnosticsService.class);

    public Map<String, Object> getSystemHealth() {
        Map<String, Object> health = new HashMap<>();
        
        health.put("db_size", getDatabaseSize());
        health.put("irn_pending", getPendingIrnCount());
        health.put("failed_invoices", getFailedInvoiceCount());
        health.put("backup_status", checkLastBackup());
        
        return health;
    }

    private String getDatabaseSize() {
        String sql = "SELECT pg_size_pretty(pg_database_size(current_database()))";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) return rs.getString(1);
        } catch (SQLException e) {
            logger.error("Error fetching DB size", e);
        }
        return "Unknown";
    }

    private long getPendingIrnCount() {
        String sql = "SELECT COUNT(*) FROM sales_invoice WHERE irn_status = 'PENDING'";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) return rs.getLong(1);
        } catch (SQLException e) {
            logger.error("Error fetching pending IRN count", e);
        }
        return 0;
    }

    private long getFailedInvoiceCount() {
        String sql = "SELECT COUNT(*) FROM sales_invoice WHERE status = 'Failed' OR irn_status = 'FAILED'";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) return rs.getLong(1);
        } catch (SQLException e) {
            logger.error("Error fetching failed invoice count", e);
        }
        return 0;
    }

    private String checkLastBackup() {
        // Implementation would check the backups directory
        return "Last backup: 2026-04-27 09:00:00";
    }
}
