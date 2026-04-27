package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GstFiledReturnDAO {
    private static final Logger logger = LoggerFactory.getLogger(GstFiledReturnDAO.class);

    public void saveFiledReturn(String taxPeriod,
                                String returnType,
                                String arn,
                                LocalDateTime filedAt,
                                String status,
                                String payloadJson,
                                Integer importedBy) throws SQLException {
        String sql = "INSERT INTO gst_filed_return (tenant_id, tax_period, return_type, arn, filed_at, status, payload, imported_by) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?)";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, taxPeriod);
            ps.setString(3, returnType);
            ps.setString(4, arn);
            ps.setTimestamp(5, filedAt != null ? Timestamp.valueOf(filedAt) : null);
            ps.setString(6, status);
            ps.setString(7, payloadJson != null ? payloadJson : "{}");
            ps.setObject(8, importedBy);
            ps.executeUpdate();
        }
    }

    public Map<String, Object> getLatestFiledReturn(String taxPeriod, String returnType) {
        String sql = "SELECT id, tax_period, return_type, arn, filed_at, status, payload::text AS payload_text, imported_by, created_at " +
                "FROM gst_filed_return WHERE tenant_id = ? AND tax_period = ? AND return_type = ? " +
                "ORDER BY created_at DESC, id DESC LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, taxPeriod);
            ps.setString(3, returnType);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", JdbcUtil.safeGetLong(rs, "id"));
                row.put("tax_period", JdbcUtil.safeGetString(rs, "tax_period"));
                row.put("return_type", JdbcUtil.safeGetString(rs, "return_type"));
                row.put("arn", JdbcUtil.safeGetString(rs, "arn"));
                row.put("filed_at", JdbcUtil.safeGetLocalDateTime(rs, "filed_at"));
                row.put("status", JdbcUtil.safeGetString(rs, "status"));
                row.put("payload_text", JdbcUtil.safeGetString(rs, "payload_text"));
                row.put("imported_by", JdbcUtil.safeGetInt(rs, "imported_by"));
                row.put("created_at", JdbcUtil.safeGetLocalDateTime(rs, "created_at"));
                return row;
            }
        } catch (SQLException e) {
            logger.error("Error loading latest GST filed return for period {} type {}", taxPeriod, returnType, e);
            return null;
        }
    }
}

