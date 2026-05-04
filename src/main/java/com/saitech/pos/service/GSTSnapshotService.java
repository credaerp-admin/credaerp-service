package com.saitech.pos.service;

import com.saitech.pos.model.GstReturnSnapshot;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

public class GSTSnapshotService {
    private static final Logger logger = LoggerFactory.getLogger(GSTSnapshotService.class);

    public void saveSnapshot(GstReturnSnapshot snapshot) {
        // L1: Save to Database
        String sql = "INSERT INTO gst_return_snapshot (tenant_id, gstin, period, type, json_data, status) " +
                     "VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, snapshot.gstin());
            ps.setString(3, snapshot.period());
            ps.setString(4, snapshot.type());
            ps.setString(5, snapshot.jsonData());
            ps.setString(6, snapshot.status());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error saving GST snapshot to DB", e);
        }

        // L2: Save to Disk (Audit Trail / Cache)
        try {
            String baseDir = System.getProperty("user.home") + "/Documents/ArogyaPOS/GST/snapshots";
            java.nio.file.Path dirPath = java.nio.file.Paths.get(baseDir, snapshot.period());
            java.nio.file.Files.createDirectories(dirPath);
            
            String fileName = snapshot.type().toLowerCase() + "_" + System.currentTimeMillis() + ".json";
            java.nio.file.Path filePath = dirPath.resolve(fileName);
            java.nio.file.Files.writeString(filePath, snapshot.jsonData());
            logger.info("L2 Disk Cache: Saved GST snapshot to {}", filePath);
        } catch (Exception e) {
            logger.warn("L2 Disk Cache failed (non-blocking): {}", e.getMessage());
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
        return new GstReturnSnapshot(
                rs.getInt("id"),
                rs.getInt("tenant_id"),
                rs.getString("gstin"),
                rs.getString("period"),
                rs.getString("type"),
                rs.getString("json_data"),
                rs.getString("status"),
                rs.getTimestamp("created_at").toLocalDateTime()
        );
    }
}
