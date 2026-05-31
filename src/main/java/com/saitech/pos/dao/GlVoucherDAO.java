package com.saitech.pos.dao;

import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.StreamingJdbcTemplate;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

/**
 * GL vouchers and balanced lines.
 */
public class GlVoucherDAO {

    public record GlLine(int accountId, BigDecimal debit, BigDecimal credit, String notes) {}

    /**
     * @return voucher id or null if duplicate source (already posted)
     */
    public Integer insertVoucherIfAbsent(Connection conn, int tenantId, LocalDate voucherDate, String voucherType,
                                         String narration, String sourceModule, int sourceId, String referenceNo,
                                         int createdBy, List<GlLine> lines) throws SQLException {
        if (lines == null || lines.isEmpty()) {
            throw new SQLException("GL voucher requires at least one line");
        }
        BigDecimal dr = BigDecimal.ZERO;
        BigDecimal cr = BigDecimal.ZERO;
        for (GlLine l : lines) {
            dr = dr.add(z(l.debit()));
            cr = cr.add(z(l.credit()));
        }
        if (dr.subtract(cr).abs().compareTo(new BigDecimal("0.0001")) > 0) {
            throw new SQLException("Unbalanced GL voucher: debit=" + dr + " credit=" + cr);
        }

        String insV = "INSERT INTO gl_voucher (tenant_id, voucher_date, voucher_type, narration, source_module, source_id, reference_no, status, created_by) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, 'POSTED', ?) ON CONFLICT (tenant_id, source_module, source_id) DO NOTHING RETURNING id";
        Integer voucherId = null;
        try (PreparedStatement ps = conn.prepareStatement(insV)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(voucherDate));
            ps.setString(3, voucherType);
            ps.setString(4, narration);
            ps.setString(5, sourceModule);
            ps.setInt(6, sourceId);
            ps.setString(7, referenceNo);
            ps.setInt(8, createdBy);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    voucherId = rs.getInt(1);
                }
            }
        }
        if (voucherId == null) {
            return null;
        }

        String insL = "INSERT INTO gl_voucher_line (tenant_id, voucher_id, line_no, account_id, debit, credit, notes) VALUES (?,?,?,?,?,?,?)";
        try (PreparedStatement ps = conn.prepareStatement(insL)) {
            int lineNo = 1;
            for (GlLine l : lines) {
                ps.setInt(1, tenantId);
                ps.setInt(2, voucherId);
                ps.setInt(3, lineNo++);
                ps.setInt(4, l.accountId());
                ps.setBigDecimal(5, z(l.debit()));
                ps.setBigDecimal(6, z(l.credit()));
                ps.setString(7, l.notes());
                ps.addBatch();
            }
            ps.executeBatch();
        }
        return voucherId;
    }

    /** Sum of debits and credits per account in date range (trial balance). */
    public java.util.List<java.util.Map<String, Object>> trialBalance(Connection conn, int tenantId,
                                                                       LocalDate start, LocalDate end) throws SQLException {
        String sql =
                "WITH filtered_vouchers AS ( " +
                "    SELECT id, tenant_id FROM gl_voucher " +
                "    WHERE tenant_id = ? AND status = 'POSTED' AND voucher_date >= ? AND voucher_date <= ? " +
                "), account_totals AS ( " +
                "    SELECT l.tenant_id, l.account_id, SUM(l.debit) AS total_debit, SUM(l.credit) AS total_credit " +
                "    FROM filtered_vouchers v " +
                "    JOIN gl_voucher_line l ON l.tenant_id = v.tenant_id AND l.voucher_id = v.id " +
                "    GROUP BY l.tenant_id, l.account_id " +
                ") " +
                "SELECT a.code, a.name, a.account_type, " +
                "       COALESCE(t.total_debit, 0) AS total_debit, " +
                "       COALESCE(t.total_credit, 0) AS total_credit " +
                "FROM gl_account a " +
                "LEFT JOIN account_totals t ON t.tenant_id = a.tenant_id AND t.account_id = a.id " +
                "WHERE a.tenant_id = ? AND a.is_active = TRUE " +
                "  AND (COALESCE(t.total_debit, 0) <> 0 OR COALESCE(t.total_credit, 0) <> 0) " +
                "ORDER BY a.account_type, a.code";
        java.util.List<java.util.Map<String, Object>> rows = new java.util.ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end));
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                    m.put("code", JdbcUtil.safeGetString(rs, "code"));
                    m.put("name", JdbcUtil.safeGetString(rs, "name"));
                    m.put("account_type", JdbcUtil.safeGetString(rs, "account_type"));
                    m.put("total_debit", JdbcUtil.safeGetBigDecimal(rs, "total_debit"));
                    m.put("total_credit", JdbcUtil.safeGetBigDecimal(rs, "total_credit"));
                    BigDecimal td = JdbcUtil.safeGetBigDecimal(rs, "total_debit");
                    BigDecimal tc = JdbcUtil.safeGetBigDecimal(rs, "total_credit");
                    m.put("net_balance", td.subtract(tc));
                    rows.add(m);
                }
            }
        }
        return rows;
    }

    public long streamTrialBalance(int tenantId, LocalDate start, LocalDate end, int fetchSize,
                                   StreamingJdbcTemplate.RowHandler rowHandler) throws Exception {
        String sql =
                "WITH filtered_vouchers AS ( " +
                "    SELECT id, tenant_id FROM gl_voucher " +
                "    WHERE tenant_id = ? AND status = 'POSTED' AND voucher_date >= ? AND voucher_date <= ? " +
                "), account_totals AS ( " +
                "    SELECT l.tenant_id, l.account_id, SUM(l.debit) AS total_debit, SUM(l.credit) AS total_credit " +
                "    FROM filtered_vouchers v " +
                "    JOIN gl_voucher_line l ON l.tenant_id = v.tenant_id AND l.voucher_id = v.id " +
                "    GROUP BY l.tenant_id, l.account_id " +
                ") " +
                "SELECT a.code, a.name, a.account_type, " +
                "       COALESCE(t.total_debit, 0) AS total_debit, " +
                "       COALESCE(t.total_credit, 0) AS total_credit, " +
                "       COALESCE(t.total_debit, 0) - COALESCE(t.total_credit, 0) AS net_balance " +
                "FROM gl_account a " +
                "LEFT JOIN account_totals t ON t.tenant_id = a.tenant_id AND t.account_id = a.id " +
                "WHERE a.tenant_id = ? AND a.is_active = TRUE " +
                "  AND (COALESCE(t.total_debit, 0) <> 0 OR COALESCE(t.total_credit, 0) <> 0) " +
                "ORDER BY a.account_type, a.code";
        return StreamingJdbcTemplate.streamQuery(sql, ps -> {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end));
            ps.setInt(4, tenantId);
        }, rowHandler, new StreamingJdbcTemplate.StreamOptions(fetchSize, 0));
    }

    public java.util.List<java.util.Map<String, Object>> voucherRegister(Connection conn, int tenantId,
                                                                          LocalDate start, LocalDate end) throws SQLException {
        String sql =
                "SELECT v.id, v.voucher_date, v.voucher_type, v.source_module, v.source_id, v.reference_no, v.narration, " +
                "       a.code AS account_code, a.name AS account_name, l.debit, l.credit, l.line_no " +
                "FROM gl_voucher v " +
                "JOIN gl_voucher_line l ON l.voucher_id = v.id AND l.tenant_id = v.tenant_id " +
                "JOIN gl_account a ON a.id = l.account_id AND a.tenant_id = l.tenant_id " +
                "WHERE v.tenant_id = ? AND v.status = 'POSTED' AND v.voucher_date >= ? AND v.voucher_date <= ? " +
                "ORDER BY v.voucher_date, v.id, l.line_no";
        java.util.List<java.util.Map<String, Object>> rows = new java.util.ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                    m.put("voucher_id", rs.getInt("id"));
                    m.put("voucher_date", rs.getDate("voucher_date").toLocalDate());
                    m.put("voucher_type", JdbcUtil.safeGetString(rs, "voucher_type"));
                    m.put("source_module", JdbcUtil.safeGetString(rs, "source_module"));
                    m.put("source_id", rs.getInt("source_id"));
                    m.put("reference_no", JdbcUtil.safeGetString(rs, "reference_no"));
                    m.put("narration", JdbcUtil.safeGetString(rs, "narration"));
                    m.put("account_code", JdbcUtil.safeGetString(rs, "account_code"));
                    m.put("account_name", JdbcUtil.safeGetString(rs, "account_name"));
                    m.put("debit", JdbcUtil.safeGetBigDecimal(rs, "debit"));
                    m.put("credit", JdbcUtil.safeGetBigDecimal(rs, "credit"));
                    m.put("line_no", rs.getInt("line_no"));
                    rows.add(m);
                }
            }
        }
        return rows;
    }

    public long streamVoucherRegister(int tenantId, LocalDate start, LocalDate end, int fetchSize,
                                      StreamingJdbcTemplate.RowHandler rowHandler) throws Exception {
        String sql =
                "SELECT v.id, v.voucher_date, v.voucher_type, v.source_module, v.source_id, v.reference_no, v.narration, " +
                "       a.code AS account_code, a.name AS account_name, l.debit, l.credit, l.line_no " +
                "FROM gl_voucher v " +
                "JOIN gl_voucher_line l ON l.voucher_id = v.id AND l.tenant_id = v.tenant_id " +
                "JOIN gl_account a ON a.id = l.account_id AND a.tenant_id = l.tenant_id " +
                "WHERE v.tenant_id = ? AND v.status = 'POSTED' AND v.voucher_date >= ? AND v.voucher_date <= ? " +
                "ORDER BY v.voucher_date, v.id, l.line_no";
        return StreamingJdbcTemplate.streamQuery(sql, ps -> {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end));
        }, rowHandler, new StreamingJdbcTemplate.StreamOptions(fetchSize, 0));
    }

    public static BigDecimal zero(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static BigDecimal z(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
