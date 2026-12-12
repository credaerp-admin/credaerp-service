package com.saitech.pos.dao;

import com.saitech.pos.model.VendorPayment;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.service.GeneralLedgerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Date;
import java.sql.Types;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public class VendorPaymentDAO {
    private static final Logger logger = LoggerFactory.getLogger(VendorPaymentDAO.class);
    private final AuditDAO auditDAO = new AuditDAO();
    private final VendorLedgerDAO vendorLedgerDAO = new VendorLedgerDAO();

    public boolean savePayment(VendorPayment payment) {
        if (payment == null || payment.getVendorId() <= 0 || payment.getPaymentDate() == null
                || payment.getAmount() == null || payment.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            logger.warn("Validation failed while saving vendor payment.");
            return false;
        }

        String sql = "INSERT INTO vendor_payment (vendor_id, payment_date, amount, payment_mode, notes, purchase_invoice_id, tenant_id) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {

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
                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        if (rs.next()) {
                            payment.setId(rs.getInt(1));
                        }
                    }

                    // 1. Update Invoice Balances (if possible)
                    if (payment.getPurchaseInvoiceId() != null && payment.getPurchaseInvoiceId() > 0) {
                        if (!updatePurchaseInvoiceBalance(conn, payment.getPurchaseInvoiceId(), payment.getAmount())) {
                            conn.rollback();
                            return false;
                        }
                    } else {
                        // Allocate across pending invoices if any exist
                        if (!allocateAcrossPendingInvoices(conn, payment.getVendorId(), payment.getAmount())) {
                            conn.rollback();
                            return false;
                        }
                        // Note: If no invoices exist, the amount remains unallocated in the invoice-level tracking
                        // but is fully captured in the Vendor Ledger as a Debit.
                    }

                    // 2. Post to Vendor Ledger (SSOT for financial position)
                    com.saitech.pos.model.VendorLedgerEntry ledgerEntry = new com.saitech.pos.model.VendorLedgerEntry();
                    ledgerEntry.setTenantId(TenantContext.getCurrentTenantId());
                    ledgerEntry.setVendorId(payment.getVendorId());
                    ledgerEntry.setTransactionDate(payment.getPaymentDate());
                    ledgerEntry.setTransactionType("PAYMENT");
                    ledgerEntry.setReferenceId(payment.getId());
                    ledgerEntry.setReferenceNo("PAY-" + payment.getId());
                    ledgerEntry.setDebitAmount(payment.getAmount() != null ? payment.getAmount() : BigDecimal.ZERO);
                    ledgerEntry.setCreditAmount(BigDecimal.ZERO);
                    ledgerEntry.setRunningBalance(BigDecimal.ZERO);
                    ledgerEntry.setNotes((payment.getNotes() != null ? payment.getNotes() : "") + (payment.getPurchaseInvoiceId() != null ? " [Bill-wise]" : " [Unallocated/Advance]"));
                    ledgerEntry.setCreatedAt(java.time.LocalDateTime.now());
                    
                    if (!vendorLedgerDAO.postEntry(conn, ledgerEntry)) {
                        conn.rollback();
                        return false;
                    }

                    // 3. Sync Vendor Master Outstanding
                    if (!syncVendorOutstandingBalance(conn, payment.getVendorId())) {
                        conn.rollback();
                        return false;
                    }

                    GeneralLedgerService.tryPostVendorPaymentVoucher(conn, payment.getId(), payment.getPaymentDate(),
                            payment.getAmount(), payment.getPaymentMode());

                    conn.commit();
                    auditDAO.log("vendor_payment", payment.getId(), "INSERT", buildAuditDescription(payment));
                    return true;
                }
            }
            } catch (SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException ex) {
                    logger.error("Error rolling back vendor payment transaction", ex);
                }
                logger.error("Error saving vendor payment", e);
            } finally {
                try {
                    conn.setAutoCommit(previousAutoCommit);
                } catch (SQLException e) {
                    logger.error("Error restoring auto-commit for vendor payment connection", e);
                }
            }
        } catch (SQLException e) {
            logger.error("Error saving vendor payment", e);
        }
        return false;
    }

    private boolean validateVendorPayment(Connection conn, VendorPayment payment) throws SQLException {
        BigDecimal storedOutstanding = getVendorOutstandingBalance(conn, payment.getVendorId());
        if (storedOutstanding == null) {
            logger.warn("Vendor {} not found for payment validation.", payment.getVendorId());
            return false;
        }
        if (payment.getPurchaseInvoiceId() != null && payment.getPurchaseInvoiceId() > 0) {
            return validateInvoicePayment(conn, payment.getVendorId(), payment.getPurchaseInvoiceId(), payment.getAmount());
        }

        BigDecimal openInvoiceBalance = getVendorOpenInvoiceBalance(conn, payment.getVendorId());
        // REMOVED: Blocking check for openInvoiceBalance <= 0. 
        // Advances are now allowed.
        
        if (payment.getAmount().compareTo(openInvoiceBalance) > 0) {
            logger.info("Vendor payment {} exceeds open invoice balance {} for vendor {}. Remaining will be treated as Advance.",
                    payment.getAmount(), openInvoiceBalance, payment.getVendorId());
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
                BigDecimal balance = JdbcUtil.safeGetBigDecimal(rs, "outstanding_balance");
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
                BigDecimal balance = JdbcUtil.safeGetBigDecimal(rs, "balance_amount");
                return balance != null && balance.compareTo(paymentAmount) >= 0;
            }
        }
    }

    private BigDecimal getVendorOpenInvoiceBalance(Connection conn, int vendorId) throws SQLException {
        String sql = "SELECT COALESCE(SUM(balance_amount), 0) FROM purchase_invoice " +
                "WHERE vendor_id = ? AND balance_amount != 0 AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, vendorId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BigDecimal balance = JdbcUtil.safeGetBigDecimal(rs, 1);
                    return balance != null ? balance : BigDecimal.ZERO;
                }
            }
        }
        return BigDecimal.ZERO;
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

    private boolean allocateAcrossPendingInvoices(Connection conn, int vendorId, BigDecimal paymentAmount) throws SQLException {
        String sql = "SELECT id, balance_amount FROM purchase_invoice " +
                "WHERE vendor_id = ? AND balance_amount > 0 AND tenant_id = ? " +
                "ORDER BY invoice_date ASC, id ASC";
        BigDecimal remaining = paymentAmount;

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, vendorId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next() && remaining.compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal invoiceBalance = JdbcUtil.safeGetBigDecimal(rs, "balance_amount");
                    if (invoiceBalance == null || invoiceBalance.compareTo(BigDecimal.ZERO) <= 0) {
                        continue;
                    }

                    BigDecimal allocation = remaining.min(invoiceBalance);
                    if (!updatePurchaseInvoiceBalance(conn, rs.getInt("id"), allocation)) {
                        return false;
                    }
                    remaining = remaining.subtract(allocation);
                }
            }
        }

        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            logger.info("Unallocated vendor payment {} for vendor {}. Amount={}",
                    paymentAmount, vendorId, remaining);
        }
        return true;
    }

    private boolean syncVendorOutstandingBalance(Connection conn, int vendorId) throws SQLException {
        return new VendorDAO().syncOutstandingBalance(conn, vendorId);
    }

    public List<VendorPayment> getPaymentsByVendor(int vendorId) {
        List<VendorPayment> payments = new ArrayList<>();
        String sql = "SELECT vp.*, v.name as vendor_name, pi.invoice_no as purchase_invoice_no " +
                     "FROM vendor_payment vp " +
                     "JOIN vendor v ON vp.vendor_id = v.id AND v.tenant_id = vp.tenant_id " +
                     "LEFT JOIN purchase_invoice pi ON vp.purchase_invoice_id = pi.id AND pi.tenant_id = vp.tenant_id " +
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

    public List<VendorPayment> getPaymentsByInvoice(int invoiceId) {
        List<VendorPayment> payments = new ArrayList<>();
        String sql = "SELECT vp.*, v.name as vendor_name, pi.invoice_no as purchase_invoice_no " +
                     "FROM vendor_payment vp " +
                     "JOIN vendor v ON vp.vendor_id = v.id AND v.tenant_id = vp.tenant_id " +
                     "LEFT JOIN purchase_invoice pi ON vp.purchase_invoice_id = pi.id AND pi.tenant_id = vp.tenant_id " +
                     "WHERE vp.purchase_invoice_id = ? AND vp.tenant_id = ? ORDER BY vp.payment_date DESC, vp.id DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            ps.setInt(2, TenantContext.getCurrentTenantId());

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    payments.add(mapResultSetToPayment(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching vendor payments by invoice", e);
        }
        return payments;
    }

    private String buildAuditDescription(VendorPayment payment) {
        StringBuilder description = new StringBuilder("Vendor payment recorded: Rs. ")
                .append(payment.getAmount())
                .append(" via ")
                .append(payment.getPaymentMode())
                .append(" for vendor ID ")
                .append(payment.getVendorId());
        if (payment.getPurchaseInvoiceId() != null && payment.getPurchaseInvoiceId() > 0) {
            description.append(" against purchase invoice ID ").append(payment.getPurchaseInvoiceId());
        } else {
            description.append(" allocated across pending purchase invoices");
        }
        return description.toString();
    }

    private VendorPayment mapResultSetToPayment(ResultSet rs) throws SQLException {
        VendorPayment vp = new VendorPayment();
        vp.setId(JdbcUtil.safeGetInt(rs, "id"));
        vp.setVendorId(JdbcUtil.safeGetInt(rs, "vendor_id"));
        vp.setVendorName(JdbcUtil.safeGetString(rs, "vendor_name"));
        vp.setPaymentDate(JdbcUtil.safeGetLocalDate(rs, "payment_date"));
        vp.setAmount(JdbcUtil.safeGetBigDecimal(rs, "amount"));
        vp.setPaymentMode(JdbcUtil.safeGetString(rs, "payment_mode"));
        vp.setNotes(JdbcUtil.safeGetString(rs, "notes"));
        vp.setPurchaseInvoiceId(JdbcUtil.safeGetInt(rs, "purchase_invoice_id"));
        if (vp.getPurchaseInvoiceId() != null && vp.getPurchaseInvoiceId() == 0) vp.setPurchaseInvoiceId(null);
        vp.setPurchaseInvoiceNo(JdbcUtil.safeGetString(rs, "purchase_invoice_no"));
        vp.setCreatedAt(JdbcUtil.safeGetLocalDateTime(rs, "created_at"));
        vp.setTenantId(JdbcUtil.safeGetInt(rs, "tenant_id"));
        return vp;
    }
}
