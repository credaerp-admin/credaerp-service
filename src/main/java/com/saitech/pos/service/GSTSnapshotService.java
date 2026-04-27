package com.saitech.pos.service;

import com.saitech.pos.model.GstReturnSnapshot;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.util.Optional;

public class GSTSnapshotService {
    private static final Logger logger = LoggerFactory.getLogger(GSTSnapshotService.class);

    public void saveSnapshot(GstReturnSnapshot snapshot) {
        String sql = "INSERT INTO gst_return_snapshot (tenant_id, gstin, period, type, json_data, status) " +
                     "VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, snapshot.getGstin());
            ps.setString(3, snapshot.getPeriod());
            ps.setString(4, snapshot.getType());
            ps.setString(5, snapshot.getJsonData());
            ps.setString(6, snapshot.getStatus());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error saving GST snapshot", e);
        }
    }

    public Optional<GstReturnSnapshot> getLatestSnapshot(String period, String type) {
        String sql = "SELECT * FROM gst_return_snapshot WHERE period = ? AND type = ? AND tenant_id = ? " +
                     "ORDER BY created_at DESC LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, period);
            ps.setString(2, type);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching GST snapshot", e);
        }
        return Optional.empty();
    }

    public void updateStatus(String period, String status) {
        String sql = "UPDATE gst_return_snapshot SET status = ? WHERE period = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setString(2, period);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error updating GST snapshot status", e);
        }
    }

    private GstReturnSnapshot mapRow(ResultSet rs) throws SQLException {
        return GstReturnSnapshot.builder()
                .id(rs.getInt("id"))
                .tenantId(rs.getInt("tenant_id"))
                .gstin(rs.getString("gstin"))
                .period(rs.getString("period"))
                .type(rs.getString("type"))
                .jsonData(rs.getString("json_data"))
                .status(rs.getString("status"))
                .createdAt(rs.getTimestamp("created_at").toLocalDateTime())
                .build();
    }
}
