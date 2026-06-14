package com.saitech.pos.service;

import com.saitech.pos.model.GstReturnSnapshot;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.SessionManager;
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
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = """
                INSERT INTO gst_return_snapshot_version
                    (tenant_id, gstin, filing_period, return_type, version_no, status, json_payload, created_by)
                VALUES (
                    ?, ?, ?, ?,
                    COALESCE((
                        SELECT MAX(version_no) + 1
                        FROM gst_return_snapshot_version
                        WHERE tenant_id = ? AND filing_period = ? AND return_type = ?
                    ), 1),
                    ?, ?::jsonb, ?
                )
                """;
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            lockSnapshotChain(conn, tenantId);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, tenantId);
                ps.setString(2, snapshot.gstin());
                ps.setString(3, snapshot.period());
                ps.setString(4, snapshot.type());
                ps.setInt(5, tenantId);
                ps.setString(6, snapshot.period());
                ps.setString(7, snapshot.type());
                ps.setString(8, snapshot.status());
                ps.setString(9, snapshot.jsonData());
                Integer userId = currentUserId();
                if (userId != null) {
                    ps.setInt(10, userId);
                } else {
                    ps.setNull(10, java.sql.Types.INTEGER);
                }
                ps.executeUpdate();
            }
            conn.commit();
        } catch (SQLException e) {
            logger.error("Error saving immutable GST snapshot version", e);
            throw new RuntimeException("GST snapshot version write failed for " + snapshot.period() + "/" + snapshot.type(), e);
        }

        // L2: Save immutable local evidence copy. Failure is surfaced because
        // GST filing evidence must not silently degrade to DB-only state.
        try {
            String baseDir = System.getProperty("user.home") + "/Documents/CredaERP/GST/snapshots";
            java.nio.file.Path dirPath = java.nio.file.Paths.get(baseDir, snapshot.period());
            java.nio.file.Files.createDirectories(dirPath);
            
            String fileName = snapshot.type().toLowerCase() + "_" + System.currentTimeMillis() + ".json";
            java.nio.file.Path filePath = dirPath.resolve(fileName);
            java.nio.file.Files.writeString(filePath, snapshot.jsonData());
            logger.info("L2 Disk Cache: Saved GST snapshot to {}", filePath);
        } catch (Exception e) {
            throw new RuntimeException("GST snapshot evidence file write failed", e);
        }
    }

    public Optional<GstReturnSnapshot> getLatestSnapshot(String period, String type) {
        String sql = """
                SELECT id, tenant_id, gstin, filing_period AS period, return_type AS type,
                       json_payload::text AS json_data, status, created_at
                FROM gst_return_snapshot_version
                WHERE filing_period = ? AND return_type = ? AND tenant_id = ?
                ORDER BY version_no DESC, id DESC
                LIMIT 1
                """;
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
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = """
                WITH latest AS (
                    SELECT DISTINCT ON (return_type)
                           tenant_id, gstin, filing_period, return_type, version_no, json_payload
                    FROM gst_return_snapshot_version
                    WHERE tenant_id = ? AND filing_period = ?
                    ORDER BY return_type, version_no DESC, id DESC
                )
                INSERT INTO gst_return_snapshot_version
                    (tenant_id, gstin, filing_period, return_type, version_no, status, json_payload, created_by)
                SELECT tenant_id, gstin, filing_period, return_type, version_no + 1, ?, json_payload, ?
                FROM latest
                """;
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            lockSnapshotChain(conn, tenantId);
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, tenantId);
                ps.setString(2, period);
                ps.setString(3, status);
                Integer userId = currentUserId();
                if (userId != null) {
                    ps.setInt(4, userId);
                } else {
                    ps.setNull(4, java.sql.Types.INTEGER);
                }
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                conn.rollback();
                throw new SQLException("No GST snapshot versions exist for period " + period);
            }
            conn.commit();
        } catch (SQLException e) {
            logger.error("Error appending GST snapshot status version", e);
            throw new RuntimeException("GST snapshot status version write failed for " + period, e);
        }
    }

    private void lockSnapshotChain(Connection conn, int tenantId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT pg_advisory_xact_lock(771102, ?)")) {
            ps.setInt(1, tenantId);
            ps.execute();
        }
    }

    private Integer currentUserId() {
        if (SessionManager.getCurrentUser() != null && SessionManager.getCurrentUser().getId() > 0) {
            return SessionManager.getCurrentUser().getId();
        }
        return null;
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
