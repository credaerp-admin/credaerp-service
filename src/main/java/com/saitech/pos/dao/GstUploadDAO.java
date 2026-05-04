package com.saitech.pos.dao;

import com.saitech.pos.model.GstUploadLog;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class GstUploadDAO {
    private static final Logger logger = LoggerFactory.getLogger(GstUploadDAO.class);

    public void saveLog(GstUploadLog log) {
        String sql = "INSERT INTO gst_upload_log (tenant_id, gstin, period, type, status, reference_id, error_json) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, log.getGstin());
            ps.setString(3, log.getPeriod());
            ps.setString(4, log.getType());
            ps.setString(5, log.getStatus());
            ps.setString(6, log.getReferenceId());
            ps.setString(7, log.getErrorJson());
            ps.executeUpdate();
            
            try (ResultSet generatedKeys = ps.getGeneratedKeys()) {
                if (generatedKeys.next()) {
                    log.setId(generatedKeys.getInt(1));
                }
            }
        } catch (SQLException e) {
            logger.error("Error saving GST upload log", e);
        }
    }

    public void updateStatus(int id, String status, String referenceId, String errorJson) {
        String sql = "UPDATE gst_upload_log SET status = ?, reference_id = COALESCE(?, reference_id), " +
                     "error_json = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setString(2, referenceId);
            ps.setString(3, errorJson);
            ps.setInt(4, id);
            ps.setInt(5, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error updating GST upload status", e);
        }
    }

    public List<GstUploadLog> getLogsByPeriod(String period) {
        List<GstUploadLog> logs = new ArrayList<>();
        String sql = "SELECT * FROM gst_upload_log WHERE period = ? AND tenant_id = ? ORDER BY created_at DESC";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, period);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            logger.debug("Fetching GST upload logs for period={}, tenantId={}", period, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    logs.add(mapRow(rs));
                }
            }
            logger.debug("Found {} upload logs for period={}", logs.size(), period);
        } catch (SQLException e) {
            logger.error("Error fetching GST upload logs for period={}: {}", period, e.getMessage(), e);
        }
        return logs;
    }

    public List<GstUploadLog> getPendingLogs() {
        List<GstUploadLog> logs = new ArrayList<>();
        String sql = "SELECT * FROM gst_upload_log WHERE status IN ('PENDING', 'FAILED') AND retry_count < 5 AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    logs.add(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching pending GST uploads", e);
        }
        return logs;
    }

    public void incrementRetry(int id) {
        String sql = "UPDATE gst_upload_log SET retry_count = retry_count + 1, last_retry_at = CURRENT_TIMESTAMP WHERE id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error incrementing retry count", e);
        }
    }

    private GstUploadLog mapRow(ResultSet rs) throws SQLException {
        return GstUploadLog.builder()
                .id(rs.getInt("id"))
                .tenantId(rs.getInt("tenant_id"))
                .gstin(rs.getString("gstin"))
                .period(rs.getString("period"))
                .type(rs.getString("type"))
                .status(rs.getString("status"))
                .referenceId(rs.getString("reference_id"))
                .errorJson(rs.getString("error_json"))
                .retryCount(rs.getInt("retry_count"))
                .lastRetryAt(JdbcUtil.safeGetLocalDateTime(rs, "last_retry_at"))
                .createdAt(JdbcUtil.safeGetLocalDateTime(rs, "created_at"))
                .updatedAt(JdbcUtil.safeGetLocalDateTime(rs, "updated_at"))
                .build();
    }
}
