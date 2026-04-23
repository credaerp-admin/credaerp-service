package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GstComplianceDAO {
    private static final Logger logger = LoggerFactory.getLogger(GstComplianceDAO.class);

    public int createFilingSnapshot(String taxPeriod, String snapshotType, String payloadJson, Integer generatedBy) throws SQLException {
        String sql = "INSERT INTO gst_filing_snapshot (tenant_id, tax_period, snapshot_type, payload, generated_by) " +
                "VALUES (?, ?, ?, ?::jsonb, ?)";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, taxPeriod);
            ps.setString(3, snapshotType);
            ps.setString(4, payloadJson != null ? payloadJson : "{}");
            ps.setObject(5, generatedBy);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        throw new SQLException("Unable to create GST filing snapshot.");
    }

    public List<Map<String, Object>> getImportBatchHistory(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT b.tax_period, b.import_type, b.status, b.source_filename, b.source_checksum, " +
                "  b.total_rows, b.imported_rows, b.error_rows, b.error_message, " +
                "  b.started_at, b.completed_at, u.full_name AS imported_by " +
                "FROM gst_portal_import_batch b " +
                "LEFT JOIN app_user u ON b.imported_by = u.id " +
                "WHERE b.tenant_id = ? AND b.tax_period BETWEEN ? AND ? " +
                "ORDER BY b.tax_period DESC, b.started_at DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, formatTaxPeriod(startDate));
            ps.setString(3, formatTaxPeriod(endDate));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("tax_period", JdbcUtil.safeGetString(rs, "tax_period"));
                    row.put("import_type", JdbcUtil.safeGetString(rs, "import_type"));
                    row.put("status", JdbcUtil.safeGetString(rs, "status"));
                    row.put("source_filename", JdbcUtil.safeGetString(rs, "source_filename"));
                    row.put("source_checksum", JdbcUtil.safeGetString(rs, "source_checksum"));
                    row.put("total_rows", JdbcUtil.safeGetInt(rs, "total_rows"));
                    row.put("imported_rows", JdbcUtil.safeGetInt(rs, "imported_rows"));
                    row.put("error_rows", JdbcUtil.safeGetInt(rs, "error_rows"));
                    row.put("error_message", JdbcUtil.safeGetString(rs, "error_message"));
                    row.put("started_at", JdbcUtil.safeGetLocalDateTime(rs, "started_at"));
                    row.put("completed_at", JdbcUtil.safeGetLocalDateTime(rs, "completed_at"));
                    row.put("imported_by", JdbcUtil.safeGetString(rs, "imported_by"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading GST import batch history", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getFilingSnapshots(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT s.tax_period, s.snapshot_type, s.created_at, u.full_name AS generated_by, s.payload::text AS payload_text " +
                "FROM gst_filing_snapshot s " +
                "LEFT JOIN app_user u ON s.generated_by = u.id " +
                "WHERE s.tenant_id = ? AND s.tax_period BETWEEN ? AND ? " +
                "ORDER BY s.tax_period DESC, s.created_at DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, formatTaxPeriod(startDate));
            ps.setString(3, formatTaxPeriod(endDate));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("tax_period", JdbcUtil.safeGetString(rs, "tax_period"));
                    row.put("snapshot_type", JdbcUtil.safeGetString(rs, "snapshot_type"));
                    row.put("created_at", JdbcUtil.safeGetLocalDateTime(rs, "created_at"));
                    row.put("generated_by", JdbcUtil.safeGetString(rs, "generated_by"));
                    row.put("payload_text", JdbcUtil.safeGetString(rs, "payload_text"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading GST filing snapshots", e);
        }
        return rows;
    }

    private String formatTaxPeriod(LocalDate date) {
        return YearMonth.from(date).toString();
    }
}

