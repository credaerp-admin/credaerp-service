package com.saitech.pos.dao;

import com.saitech.pos.model.CustomerPayment;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.util.DashboardCache;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.service.GeneralLedgerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CustomerPaymentDAO {
    private static final Logger logger = LoggerFactory.getLogger(CustomerPaymentDAO.class);
    private final AuditDAO auditDAO = new AuditDAO();
    private String lastErrorMessage;

    public String getLastErrorMessage() {
        return lastErrorMessage;
    }

    public boolean savePayment(CustomerPayment payment) throws SQLException {
        if (payment == null || payment.getCustomerId() <= 0 || payment.getPaymentDate() == null
                || payment.getAmount() == null || payment.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            logger.warn("Validation failed while saving customer payment.");
            throw new IllegalArgumentException("Customer, payment date, and a valid positive amount are required.");
        }

        String sql = "INSERT INTO customer_payment (receipt_no, customer_id, payment_date, amount, payment_mode, notes, sales_invoice_id, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            try {
                conn.setAutoCommit(false);

                if (!validateCustomerPayment(conn, payment)) {
                    conn.rollback();
                    throw new SQLException("Payment validation failed: payment amount exceeds customer or invoice balance.");
                }

                try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, null);
                    ps.setInt(2, payment.getCustomerId());
                    ps.setDate(3, Date.valueOf(payment.getPaymentDate()));
                    ps.setBigDecimal(4, payment.getAmount());
                    ps.setString(5, payment.getPaymentMode());
                    ps.setString(6, payment.getNotes());
                    if (payment.getSalesInvoiceId() != null && payment.getSalesInvoiceId() > 0) {
                        ps.setInt(7, payment.getSalesInvoiceId());
                    } else {
                        ps.setNull(7, Types.INTEGER);
                    }
                    ps.setInt(8, TenantContext.getCurrentTenantId());

                    if (ps.executeUpdate() == 0) {
                        conn.rollback();
                        throw new SQLException("Failed to insert customer payment record.");
                    }

                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        if (rs.next()) {
                            payment.setId(rs.getInt(1));
                        }
                    }
                }

                if (!assignReceiptNo(conn, payment)) {
                    conn.rollback();
                    throw new SQLException("Failed to generate receipt number for customer payment.");
                }

                if (payment.getSalesInvoiceId() != null && payment.getSalesInvoiceId() > 0) {
                    if (!updateSalesInvoiceBalance(conn, payment.getSalesInvoiceId(), payment.getAmount(), payment.getPaymentMode(), payment.getReceiptNo())) {
                        conn.rollback();
                        throw new SQLException("Failed to update sales invoice balance. Invoice may already be paid.");
                    }
                } else {
                    allocateAcrossPendingInvoices(conn, payment.getCustomerId(), payment.getAmount(), payment.getPaymentMode(), payment.getReceiptNo());
                }

                // Post to Customer Ledger
                CustomerLedgerDAO customerLedgerDAO = new CustomerLedgerDAO();
                com.saitech.pos.model.CustomerLedgerEntry ledgerEntry = com.saitech.pos.model.CustomerLedgerEntry.builder()
                        .customerId(payment.getCustomerId())
                        .transactionDate(payment.getPaymentDate())
                        .transactionType("PAYMENT")
                        .referenceId(payment.getId())
                        .referenceNo(payment.getReceiptNo())
                        .debitAmount(BigDecimal.ZERO)
                        .creditAmount(payment.getAmount())
                        .notes(payment.getNotes() != null ? payment.getNotes() : "Customer Payment")
                        .build();
                customerLedgerDAO.postEntry(conn, ledgerEntry);

                // Customer balance is synced automatically inside customerLedgerDAO.postEntry() (SSOT Fix)

                GeneralLedgerService.tryPostCustomerPaymentVoucher(conn, payment.getId(), payment.getPaymentDate(),
                        payment.getAmount(), payment.getReceiptNo(), payment.getPaymentMode());

                conn.commit();
                // Invalidate the dashboard cache so the next dashboard load reflects
                // this customer receipt (cash/UPI collected against an outstanding credit).
                DashboardCache.invalidate(TenantContext.getCurrentTenantId());
                auditDAO.log(conn, "customer_payment", payment.getId(), "INSERT", buildAuditDescription(payment));
                return true;
            } catch (SQLException e) {
                this.lastErrorMessage = e.getMessage();
                try {
                    conn.rollback();
                } catch (SQLException rollbackError) {
                    logger.error("Error rolling back customer payment transaction", rollbackError);
                }
                logger.error("Error saving customer payment", e);
                throw e;
            } finally {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                } catch (SQLException autoCommitEx) {
                    logger.error("Failed to restore auto-commit", autoCommitEx);
                }
            }
        }
    }

    public List<SaleInvoice> getPendingInvoicesByCustomer(int customerId) {
        List<SaleInvoice> invoices = new ArrayList<>();
        String sql = "SELECT id, invoice_no, invoice_date, customer_id, net_amount, paid_amount, balance_amount, payment_status, status " +
                "FROM sales_invoice " +
                "WHERE customer_id = ? AND balance_amount > 0 AND (status IS NULL OR status <> 'Cancelled') AND tenant_id = ? " +
                "ORDER BY invoice_date ASC, id ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, customerId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SaleInvoice invoice = new SaleInvoice();
                    invoice.setId(JdbcUtil.safeGetInt(rs, "id"));
                    invoice.setInvoiceNo(JdbcUtil.safeGetString(rs, "invoice_no"));
                    invoice.setInvoiceDate(JdbcUtil.safeGetLocalDateTime(rs, "invoice_date"));
                    invoice.setCustomerId(JdbcUtil.safeGetInt(rs, "customer_id"));
                    invoice.setNetAmount(JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                    invoice.setPaidAmount(JdbcUtil.safeGetBigDecimal(rs, "paid_amount"));
                    invoice.setBalanceAmount(JdbcUtil.safeGetBigDecimal(rs, "balance_amount"));
                    invoice.setPaymentStatus(JdbcUtil.safeGetString(rs, "payment_status"));
                    invoice.setStatus(JdbcUtil.safeGetString(rs, "status"));
                    invoices.add(invoice);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching pending invoices for customer {}", customerId, e);
        }
        return invoices;
    }

    private boolean assignReceiptNo(Connection conn, CustomerPayment payment) throws SQLException {
        String prefix = "CPR-";
        String receiptNo = prefix + String.format("%06d", payment.getId());
        String sql = "UPDATE customer_payment SET receipt_no = ? WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, receiptNo);
            ps.setInt(2, payment.getId());
            ps.setInt(3, TenantContext.getCurrentTenantId());
            if (ps.executeUpdate() == 0) {
                return false;
            }
        }
        payment.setReceiptNo(receiptNo);
        return true;
    }

    private boolean validateCustomerPayment(Connection conn, CustomerPayment payment) throws SQLException {
        // High-fidelity validation: Customer must exist, but advances are now allowed
        String sqlCheck = "SELECT id FROM customer WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sqlCheck)) {
            ps.setInt(1, payment.getCustomerId());
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    logger.warn("Customer {} not found for payment validation.", payment.getCustomerId());
                    return false;
                }
            }
        }

        if (payment.getSalesInvoiceId() != null && payment.getSalesInvoiceId() > 0) {
            return validateInvoicePayment(conn, payment.getCustomerId(), payment.getSalesInvoiceId(), payment.getAmount());
        }

        // Advance payments are now supported (Enterprise-grade accounting)
        return true;
    }

    private BigDecimal getCustomerOutstandingBalance(Connection conn, int customerId) throws SQLException {
        String sql = "SELECT credit_balance FROM customer WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, customerId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return JdbcUtil.safeGetBigDecimal(rs, "credit_balance");
            }
        }
    }

    private boolean validateInvoicePayment(Connection conn, int customerId, int invoiceId, BigDecimal paymentAmount)
            throws SQLException {
        String sql = "SELECT customer_id, balance_amount, status FROM sales_invoice WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    logger.warn("Sales invoice {} not found for customer payment validation.", invoiceId);
                    return false;
                }
                if (rs.getInt("customer_id") != customerId) {
                    logger.warn("Sales invoice {} does not belong to customer {}.", invoiceId, customerId);
                    return false;
                }
                if ("Cancelled".equalsIgnoreCase(rs.getString("status"))) {
                    logger.warn("Sales invoice {} is cancelled and cannot receive payment.", invoiceId);
                    return false;
                }
                BigDecimal balance = JdbcUtil.safeGetBigDecimal(rs, "balance_amount");
                return balance.compareTo(paymentAmount) >= 0;
            }
        }
    }

    private BigDecimal getCustomerOpenInvoiceBalance(Connection conn, int customerId) throws SQLException {
        String sql = "SELECT COALESCE(SUM(balance_amount), 0) FROM sales_invoice " +
                "WHERE customer_id = ? AND balance_amount > 0 AND (status IS NULL OR status <> 'Cancelled') AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, customerId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return JdbcUtil.safeGetBigDecimal(rs, 1);
                }
            }
        }
        return BigDecimal.ZERO;
    }

    private boolean updateSalesInvoiceBalance(Connection conn, int invoiceId, BigDecimal paymentAmount) throws SQLException {
        return updateSalesInvoiceBalance(conn, invoiceId, paymentAmount, "Cash", null);
    }

    private boolean updateSalesInvoiceBalance(Connection conn, int invoiceId, BigDecimal paymentAmount,
                                               String paymentMode, String receiptNo) throws SQLException {
        String sql = "UPDATE sales_invoice SET balance_amount = balance_amount - ?, " +
                "paid_amount = paid_amount + ?, " +
                "payment_status = CASE " +
                "WHEN balance_amount - ? <= 0 THEN 'Paid' " +
                "WHEN paid_amount + ? > 0 THEN 'Partial' " +
                "ELSE 'Pending' END " +
                "WHERE id = ? AND tenant_id = ? AND balance_amount >= ? AND (status IS NULL OR status <> 'Cancelled')";
        boolean updated = false;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, paymentAmount);
            ps.setBigDecimal(2, paymentAmount);
            ps.setBigDecimal(3, paymentAmount);
            ps.setBigDecimal(4, paymentAmount);
            ps.setInt(5, invoiceId);
            ps.setInt(6, TenantContext.getCurrentTenantId());
            ps.setBigDecimal(7, paymentAmount);
            updated = ps.executeUpdate() > 0;
        }

        if (updated) {
            syncSalesInvoicePaymentsOnSettlement(conn, invoiceId, paymentAmount, paymentMode, receiptNo);
        }
        return updated;
    }

    private void syncSalesInvoicePaymentsOnSettlement(Connection conn, int invoiceId, BigDecimal paymentAmount,
                                                      String paymentMode, String receiptNo) throws SQLException {
        if (paymentAmount == null || paymentAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        int tenantId = TenantContext.getCurrentTenantId();
        String mode = (paymentMode != null && !paymentMode.isBlank()) ? paymentMode.trim() : "Cash";

        // 1. Identify existing Credit payment lines for this invoice to deduct or replace
        String selectCreditSql = "SELECT id, amount, line_no FROM sales_invoice_payment " +
                "WHERE sales_invoice_id = ? AND tenant_id = ? AND UPPER(payment_mode) = 'CREDIT' " +
                "ORDER BY line_no, id";

        BigDecimal remainingToAdjust = paymentAmount;
        List<Integer> rowsToDelete = new ArrayList<>();
        Map<Integer, BigDecimal> rowsToUpdate = new HashMap<>();

        try (PreparedStatement ps = conn.prepareStatement(selectCreditSql)) {
            ps.setInt(1, invoiceId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next() && remainingToAdjust.compareTo(BigDecimal.ZERO) > 0) {
                    int rowId = rs.getInt("id");
                    BigDecimal lineAmount = JdbcUtil.safeGetBigDecimal(rs, "amount");
                    if (lineAmount.compareTo(remainingToAdjust) <= 0) {
                        rowsToDelete.add(rowId);
                        remainingToAdjust = remainingToAdjust.subtract(lineAmount);
                    } else {
                        rowsToUpdate.put(rowId, lineAmount.subtract(remainingToAdjust));
                        remainingToAdjust = BigDecimal.ZERO;
                    }
                }
            }
        }

        // Apply Credit row deletions
        if (!rowsToDelete.isEmpty()) {
            String delSql = "DELETE FROM sales_invoice_payment WHERE id = ? AND tenant_id = ?";
            try (PreparedStatement psDel = conn.prepareStatement(delSql)) {
                for (int delId : rowsToDelete) {
                    psDel.setInt(1, delId);
                    psDel.setInt(2, tenantId);
                    psDel.addBatch();
                }
                psDel.executeBatch();
            }
        }

        // Apply Credit row reductions
        if (!rowsToUpdate.isEmpty()) {
            String updateSql = "UPDATE sales_invoice_payment SET amount = ? WHERE id = ? AND tenant_id = ?";
            try (PreparedStatement psUpd = conn.prepareStatement(updateSql)) {
                for (Map.Entry<Integer, BigDecimal> entry : rowsToUpdate.entrySet()) {
                    psUpd.setBigDecimal(1, entry.getValue());
                    psUpd.setInt(2, entry.getKey());
                    psUpd.setInt(3, tenantId);
                    psUpd.addBatch();
                }
                psUpd.executeBatch();
            }
        }

        // 2. Insert the actual settlement payment line into sales_invoice_payment
        int nextLineNo = 1;
        String maxLineSql = "SELECT COALESCE(MAX(line_no), 0) + 1 FROM sales_invoice_payment WHERE sales_invoice_id = ? AND tenant_id = ?";
        try (PreparedStatement psMax = conn.prepareStatement(maxLineSql)) {
            psMax.setInt(1, invoiceId);
            psMax.setInt(2, tenantId);
            try (ResultSet rs = psMax.executeQuery()) {
                if (rs.next()) {
                    nextLineNo = rs.getInt(1);
                }
            }
        }

        String insertPaymentSql = "INSERT INTO sales_invoice_payment " +
                "(sales_invoice_id, line_no, payment_mode, amount, transaction_id, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement psIns = conn.prepareStatement(insertPaymentSql)) {
            psIns.setInt(1, invoiceId);
            psIns.setInt(2, nextLineNo);
            psIns.setString(3, mode);
            psIns.setBigDecimal(4, paymentAmount);
            psIns.setString(5, receiptNo);
            psIns.setInt(6, tenantId);
            psIns.executeUpdate();
        }

        // 3. Update sales_invoice.payment_mode based on current active payment lines
        String selectActiveModesSql = "SELECT DISTINCT payment_mode FROM sales_invoice_payment " +
                "WHERE sales_invoice_id = ? AND tenant_id = ? AND amount > 0 ORDER BY payment_mode";
        List<String> activeModes = new ArrayList<>();
        try (PreparedStatement psModes = conn.prepareStatement(selectActiveModesSql)) {
            psModes.setInt(1, invoiceId);
            psModes.setInt(2, tenantId);
            try (ResultSet rs = psModes.executeQuery()) {
                while (rs.next()) {
                    String m = rs.getString("payment_mode");
                    if (m != null && !m.isBlank()) {
                        activeModes.add(m.trim());
                    }
                }
            }
        }

        String updatedPaymentMode;
        if (activeModes.isEmpty()) {
            updatedPaymentMode = mode;
        } else if (activeModes.size() == 1) {
            updatedPaymentMode = activeModes.get(0);
        } else {
            updatedPaymentMode = String.join(" + ", activeModes);
        }

        String updateHeaderModeSql = "UPDATE sales_invoice SET payment_mode = ? WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement psHeader = conn.prepareStatement(updateHeaderModeSql)) {
            psHeader.setString(1, updatedPaymentMode);
            psHeader.setInt(2, invoiceId);
            psHeader.setInt(3, tenantId);
            psHeader.executeUpdate();
        }
    }

    private boolean allocateAcrossPendingInvoices(Connection conn, int customerId, BigDecimal paymentAmount,
                                                   String paymentMode, String receiptNo) throws SQLException {
        String sql = "SELECT id, balance_amount FROM sales_invoice " +
                "WHERE customer_id = ? AND balance_amount > 0 AND (status IS NULL OR status <> 'Cancelled') AND tenant_id = ? " +
                "ORDER BY invoice_date ASC, id ASC";
        BigDecimal remaining = paymentAmount;

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, customerId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next() && remaining.compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal invoiceBalance = JdbcUtil.safeGetBigDecimal(rs, "balance_amount");
                    if (invoiceBalance.compareTo(BigDecimal.ZERO) <= 0) {
                        continue;
                    }
                    BigDecimal allocation = remaining.min(invoiceBalance);
                    if (!updateSalesInvoiceBalance(conn, rs.getInt("id"), allocation, paymentMode, receiptNo)) {
                        return false;
                    }
                    remaining = remaining.subtract(allocation);
                }
            }
        }

        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            logger.info("Customer payment of {} for customer {} has unallocated advance of {}",
                    paymentAmount, customerId, remaining);
        }
        return true;
    }



    public List<CustomerPayment> getPaymentsByInvoice(int invoiceId) {
        List<CustomerPayment> payments = new ArrayList<>();
        String sql = "SELECT cp.*, c.name as customer_name, si.invoice_no as sales_invoice_no " +
                "FROM customer_payment cp " +
                "JOIN customer c ON cp.customer_id = c.id AND c.tenant_id = cp.tenant_id " +
                "LEFT JOIN sales_invoice si ON cp.sales_invoice_id = si.id AND si.tenant_id = cp.tenant_id " +
                "WHERE cp.sales_invoice_id = ? AND cp.tenant_id = ? ORDER BY cp.payment_date DESC, cp.id DESC";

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
            logger.error("Error fetching customer payments by invoice", e);
        }
        return payments;
    }

    private CustomerPayment mapResultSetToPayment(ResultSet rs) throws SQLException {
        CustomerPayment cp = new CustomerPayment();
        cp.setId(JdbcUtil.safeGetInt(rs, "id"));
        cp.setReceiptNo(JdbcUtil.safeGetString(rs, "receipt_no"));
        cp.setCustomerId(JdbcUtil.safeGetInt(rs, "customer_id"));
        cp.setCustomerName(JdbcUtil.safeGetString(rs, "customer_name"));
        cp.setPaymentDate(JdbcUtil.safeGetLocalDate(rs, "payment_date"));
        cp.setAmount(JdbcUtil.safeGetBigDecimal(rs, "amount"));
        cp.setPaymentMode(JdbcUtil.safeGetString(rs, "payment_mode"));
        cp.setNotes(JdbcUtil.safeGetString(rs, "notes"));
        cp.setSalesInvoiceId(JdbcUtil.safeGetInt(rs, "sales_invoice_id"));
        if (cp.getSalesInvoiceId() != null && cp.getSalesInvoiceId() == 0) cp.setSalesInvoiceId(null);
        cp.setSalesInvoiceNo(JdbcUtil.safeGetString(rs, "sales_invoice_no"));
        cp.setCreatedAt(JdbcUtil.safeGetLocalDateTime(rs, "created_at"));
        cp.setTenantId(JdbcUtil.safeGetInt(rs, "tenant_id"));
        return cp;
    }

    private String buildAuditDescription(CustomerPayment payment) {
        StringBuilder description = new StringBuilder("Customer payment recorded: Rs. ")
                .append(payment.getAmount())
                .append(" via ")
                .append(payment.getPaymentMode())
                .append(" [")
                .append(payment.getReceiptNo())
                .append("]")
                .append(" for customer ID ")
                .append(payment.getCustomerId());
        if (payment.getSalesInvoiceId() != null && payment.getSalesInvoiceId() > 0) {
            description.append(" against sales invoice ID ").append(payment.getSalesInvoiceId());
        } else {
            description.append(" allocated across pending sales invoices");
        }
        return description.toString();
    }


}
