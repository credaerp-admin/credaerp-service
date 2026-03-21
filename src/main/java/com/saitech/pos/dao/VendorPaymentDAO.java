package com.saitech.pos.dao;

import com.saitech.pos.model.VendorPayment;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public class VendorPaymentDAO {
    private static final Logger logger = LoggerFactory.getLogger(VendorPaymentDAO.class);
    private VendorDAO vendorDAO = new VendorDAO();

    public boolean savePayment(VendorPayment payment) {
        if (payment == null || payment.getVendorId() <= 0 || payment.getPaymentDate() == null
                || payment.getAmount() == null || payment.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            logger.warn("Validation failed while saving vendor payment.");
            return false;
        }

        String sql = "INSERT INTO vendor_payment (vendor_id, payment_date, amount, payment_mode, notes, purchase_invoice_id, tenant_id) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?)";

        Connection conn = null;
        try {
            conn = DatabaseUtil.getConnection();
            conn.setAutoCommit(false);

            try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                if (!validateVendorPayment(conn, payment)) {
                    conn.rollback();
                    return false;
                }

                ps.setInt(1, payment.getVendorId());
                ps.setDate(2, Date.valueOf(payment.getPaymentDate()));
                ps.setBigDecimal(3, payment.getAmount());
                ps.setString(4, payment.getPaymentMode());
                ps.setString(5, payment.getNotes());
                if (payment.getPurchaseInvoiceId() != null && payment.getPurchaseInvoiceId() > 0) {
                    ps.setInt(6, payment.getPurchaseInvoiceId());
                } else {
                    ps.setNull(6, Types.INTEGER);
                }
                ps.setInt(7, TenantContext.getCurrentTenantId());

                int affected = ps.executeUpdate();
                if (affected > 0) {
                    ResultSet rs = ps.getGeneratedKeys();
                    if (rs.next()) {
                        payment.setId(rs.getInt(1));
                    }
                    // Update Vendor Outstanding Balance (Payment reduces debt)
                    if (!vendorDAO.updateOutstandingBalance(conn, payment.getVendorId(), payment.getAmount().negate())) {
                        conn.rollback();
                        return false;
                    }

                    // Update specific Purchase Invoice balance if linked
                    if (payment.getPurchaseInvoiceId() != null && payment.getPurchaseInvoiceId() > 0) {
                        if (!updatePurchaseInvoiceBalance(conn, payment.getPurchaseInvoiceId(), payment.getAmount())) {
                            conn.rollback();
                            return false;
                        }
                    }
                    conn.commit();
                    return true;
                }
            }
        } catch (SQLException e) {
            if (conn != null) {
                try {
                    conn.rollback();
                } catch (SQLException ex) {
                    logger.error("Error rolling back vendor payment transaction", ex);
                }
            }
            logger.error("Error saving vendor payment", e);
        } finally {
            if (conn != null) {
                try {
                    conn.setAutoCommit(true);
                    conn.close();
                } catch (SQLException e) {
                    logger.error("Error closing vendor payment connection", e);
                }
            }
        }
        return false;
    }

    private boolean validateVendorPayment(Connection conn, VendorPayment payment) throws SQLException {
        BigDecimal vendorOutstanding = getVendorOutstandingBalance(conn, payment.getVendorId());
        if (vendorOutstanding == null) {
            logger.warn("Vendor {} not found for payment validation.", payment.getVendorId());
            return false;
        }
        if (payment.getAmount().compareTo(vendorOutstanding) > 0) {
            logger.warn("Vendor payment {} exceeds outstanding balance {} for vendor {}.",
                    payment.getAmount(), vendorOutstanding, payment.getVendorId());
            return false;
        }
        if (payment.getPurchaseInvoiceId() != null && payment.getPurchaseInvoiceId() > 0) {
            return validateInvoicePayment(conn, payment.getVendorId(), payment.getPurchaseInvoiceId(), payment.getAmount());
        }
        return true;
    }

    private BigDecimal getVendorOutstandingBalance(Connection conn, int vendorId) throws SQLException {
        String sql = "SELECT outstanding_balance FROM vendor WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, vendorId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                BigDecimal balance = rs.getBigDecimal("outstanding_balance");
                return balance != null ? balance : BigDecimal.ZERO;
            }
        }
    }

    private boolean validateInvoicePayment(Connection conn, int vendorId, int invoiceId, BigDecimal paymentAmount) throws SQLException {
        String sql = "SELECT vendor_id, balance_amount FROM purchase_invoice WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    logger.warn("Purchase invoice {} not found for payment validation.", invoiceId);
                    return false;
                }
                if (rs.getInt("vendor_id") != vendorId) {
                    logger.warn("Invoice {} does not belong to vendor {}.", invoiceId, vendorId);
                    return false;
                }
                BigDecimal balance = rs.getBigDecimal("balance_amount");
                return balance != null && balance.compareTo(paymentAmount) >= 0;
            }
        }
    }

    private boolean updatePurchaseInvoiceBalance(Connection conn, int invoiceId, BigDecimal paymentAmount) throws SQLException {
        String sql = "UPDATE purchase_invoice SET balance_amount = balance_amount - ?, " +
                     "paid_amount = paid_amount + ?, " +
                     "payment_status = CASE " +
                     "WHEN balance_amount - ? <= 0 THEN 'Paid' " +
                     "WHEN paid_amount + ? > 0 THEN 'Partial' " +
                     "ELSE 'Pending' END " +
                     "WHERE id = ? AND tenant_id = ? AND balance_amount >= ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, paymentAmount);
            ps.setBigDecimal(2, paymentAmount);
            ps.setBigDecimal(3, paymentAmount);
            ps.setBigDecimal(4, paymentAmount);
            ps.setInt(5, invoiceId);
            ps.setInt(6, TenantContext.getCurrentTenantId());
            ps.setBigDecimal(7, paymentAmount);
            return ps.executeUpdate() > 0;
        }
    }

    public List<VendorPayment> getPaymentsByVendor(int vendorId) {
        List<VendorPayment> payments = new ArrayList<>();
        String sql = "SELECT vp.*, v.name as vendor_name, pi.invoice_no as purchase_invoice_no " +
                     "FROM vendor_payment vp " +
                     "JOIN vendor v ON vp.vendor_id = v.id " +
                     "LEFT JOIN purchase_invoice pi ON vp.purchase_invoice_id = pi.id " +
                     "WHERE vp.vendor_id = ? AND vp.tenant_id = ? ORDER BY vp.payment_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, vendorId);
            ps.setInt(2, TenantContext.getCurrentTenantId());

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    payments.add(mapResultSetToPayment(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching vendor payments", e);
        }
        return payments;
    }

    private VendorPayment mapResultSetToPayment(ResultSet rs) throws SQLException {
        VendorPayment vp = new VendorPayment();
        vp.setId(rs.getInt("id"));
        vp.setVendorId(rs.getInt("vendor_id"));
        vp.setVendorName(rs.getString("vendor_name"));
        vp.setPaymentDate(rs.getDate("payment_date").toLocalDate());
        vp.setAmount(rs.getBigDecimal("amount"));
        vp.setPaymentMode(rs.getString("payment_mode"));
        vp.setNotes(rs.getString("notes"));
        vp.setPurchaseInvoiceId(rs.getInt("purchase_invoice_id"));
        if (rs.wasNull()) vp.setPurchaseInvoiceId(null);
        vp.setPurchaseInvoiceNo(rs.getString("purchase_invoice_no"));
        vp.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
        vp.setTenantId(rs.getInt("tenant_id"));
        return vp;
    }
}
