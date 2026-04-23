package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GstGstr1ManualRowDAO {
    private static final Logger logger = LoggerFactory.getLogger(GstGstr1ManualRowDAO.class);

    public void replaceSectionRows(String taxPeriod, String section, List<String> payloadJsonRows, Integer importedBy) throws SQLException {
        if (taxPeriod == null || taxPeriod.isBlank() || section == null || section.isBlank()) {
            throw new IllegalArgumentException("taxPeriod and section are required.");
        }
        String tp = taxPeriod.trim();
        String sec = section.trim().toUpperCase();

        Connection conn = null;
        boolean originalAutoCommit = true;
        try {
            conn = DatabaseUtil.getConnection();
            originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);

            String deleteSql = "DELETE FROM gst_gstr1_manual_row WHERE tenant_id = ? AND tax_period = ? AND section = ? AND source = 'MANUAL_IMPORT'";
            try (PreparedStatement ps = conn.prepareStatement(deleteSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                ps.setString(2, tp);
                ps.setString(3, sec);
                ps.executeUpdate();
            }

            if (payloadJsonRows != null && !payloadJsonRows.isEmpty()) {
                String insertSql = "INSERT INTO gst_gstr1_manual_row (tenant_id, tax_period, section, source, payload, imported_by) " +
                        "VALUES (?, ?, ?, 'MANUAL_IMPORT', ?::jsonb, ?)";
                try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    for (String payload : payloadJsonRows) {
                        ps.setInt(1, TenantContext.getCurrentTenantId());
                        ps.setString(2, tp);
                        ps.setString(3, sec);
                        ps.setString(4, payload != null ? payload : "{}");
                        ps.setObject(5, importedBy);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }

            conn.commit();
        } catch (SQLException e) {
            if (conn != null) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackEx) {
                    logger.error("Failed to rollback manual GSTR-1 import", rollbackEx);
                }
            }
            throw e;
        } finally {
            if (conn != null) {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                    conn.close();
                } catch (SQLException closeEx) {
                    logger.error("Failed to close connection after manual GSTR-1 import", closeEx);
                }
            }
        }
    }

    public List<Map<String, Object>> getSectionRows(String taxPeriod, String section) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT id, section, payload::text AS payload_text, imported_by, created_at " +
                "FROM gst_gstr1_manual_row WHERE tenant_id = ? AND tax_period = ? AND section = ? AND source = 'MANUAL_IMPORT' " +
                "ORDER BY created_at ASC, id ASC";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, taxPeriod);
            ps.setString(3, section);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("section", JdbcUtil.safeGetString(rs, "section"));
                    row.put("payload_text", JdbcUtil.safeGetString(rs, "payload_text"));
                    row.put("imported_by", JdbcUtil.safeGetInt(rs, "imported_by"));
                    row.put("created_at", JdbcUtil.safeGetLocalDateTime(rs, "created_at"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to load manual GSTR-1 rows for {} {}", taxPeriod, section, e);
        }
        return rows;
    }
}

