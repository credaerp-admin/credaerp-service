package com.saitech.pos.dao;

import com.saitech.pos.model.AdvanceOrderRefund;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class AdvanceOrderRefundDAO {

    public AdvanceOrderRefund insertRefund(Connection conn, AdvanceOrderRefund refund) throws SQLException {
        if (refund == null) {
            throw new IllegalArgumentException("Refund details are required.");
        }
        BigDecimal amount = refund.getAmount() != null ? refund.getAmount() : BigDecimal.ZERO;
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Refund amount must be greater than zero.");
        }
        int tenantId = refund.getTenantId() > 0 ? refund.getTenantId() : TenantContext.getCurrentTenantId();
        int userId = refund.getCreatedBy() > 0
                ? refund.getCreatedBy()
                : (SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0);
        String refundNo = refund.getRefundNo() != null && !refund.getRefundNo().isBlank()
                ? refund.getRefundNo().trim()
                : generateRefundNo(refund.getAdvanceOrderId());
        LocalDateTime refundDate = refund.getRefundDate() != null ? refund.getRefundDate() : LocalDateTime.now();

        String sql = "INSERT INTO advance_order_refund " +
                "(advance_order_id, customer_id, refund_no, refund_date, amount, refund_mode, external_reference_no, reason, created_by, tenant_id, created_at) " +
                "VALUES (?,?,?,?,?,?,?,?,?,?,NOW())";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, refund.getAdvanceOrderId());
            if (refund.getCustomerId() > 0) {
                ps.setInt(2, refund.getCustomerId());
            } else {
                ps.setNull(2, java.sql.Types.INTEGER);
            }
            ps.setString(3, refundNo);
            ps.setTimestamp(4, Timestamp.valueOf(refundDate));
            ps.setBigDecimal(5, amount);
            ps.setString(6, refund.getRefundMode());
            ps.setString(7, refund.getExternalReferenceNo());
            ps.setString(8, refund.getReason());
            if (userId > 0) {
                ps.setInt(9, userId);
            } else {
                ps.setNull(9, java.sql.Types.INTEGER);
            }
            ps.setInt(10, tenantId);
            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    refund.setId(keys.getInt(1));
                }
            }
        }

        refund.setRefundNo(refundNo);
        refund.setRefundDate(refundDate);
        refund.setAmount(amount);
        refund.setTenantId(tenantId);
        refund.setCreatedBy(userId);
        return refund;
    }

    public BigDecimal getRefundedAmount(Connection conn, int advanceOrderId, int tenantId) throws SQLException {
        String sql = "SELECT COALESCE(SUM(amount), 0) AS refunded_amount " +
                "FROM advance_order_refund WHERE advance_order_id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, advanceOrderId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? JdbcUtil.safeGetBigDecimal(rs, "refunded_amount") : BigDecimal.ZERO;
            }
        }
    }

    private String generateRefundNo(int advanceOrderId) {
        String suffix = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS"));
        return "AOR-" + advanceOrderId + "-" + suffix;
    }
}
