package com.saitech.pos.dao;

import com.saitech.pos.model.CustomerPayment;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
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
import java.util.List;

public class CustomerPaymentDAO {
    private static final Logger logger = LoggerFactory.getLogger(CustomerPaymentDAO.class);
    private final AuditDAO auditDAO = new AuditDAO();

    public boolean savePayment(CustomerPayment payment) {
        if (payment == null || payment.getCustomerId() <= 0 || payment.getPaymentDate() == null
                || payment.getAmount() == null || payment.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            logger.warn("Validation failed while saving customer payment.");
            return false;
        }

        String sql = "INSERT INTO customer_payment (receipt_no, customer_id, payment_date, amount, payment_mode, notes, sales_invoice_id, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

        Connection conn = null;
        try {
            conn = DatabaseUtil.getConnection();
            conn.setAutoCommit(false);

            if (!validateCustomerPayment(conn, payment)) {
                conn.rollback();
                return false;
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
                    return false;
                }

                try (ResultSet rs = ps.getGeneratedKeys()) {
                    if (rs.next()) {
                        payment.setId(rs.getInt(1));
                    }
                }
            }

            if (!assignReceiptNo(conn, payment)) {
                conn.rollback();
                return false;
            }

            if (payment.getSalesInvoiceId() != null && payment.getSalesInvoiceId() > 0) {
                if (!updateSalesInvoiceBalance(conn, payment.getSalesInvoiceId(), payment.getAmount())) {
                    conn.rollback();
                    return false;
                }
            } else if (!allocateAcrossPendingInvoices(conn, payment.getCustomerId(), payment.getAmount())) {
                conn.rollback();
                return false;
            }

            if (!syncCustomerCreditBalance(conn, payment.getCustomerId())) {
                conn.rollback();
                return false;
            }

            conn.commit();
            auditDAO.log("customer_payment", payment.getId(), "INSERT", buildAuditDescription(payment));
            return true;
        } catch (SQLException e) {
            if (conn != null) {
                try {
                    conn.rollback();
                } catch (SQLException ex) {
                    logger.error("Error rolling back customer payment transaction", ex);
                }
            }
            logger.error("Error saving customer payment", e);
        } finally {
            if (conn != null) {
                try {
                    conn.setAutoCommit(true);
                    conn.close();
                } catch (SQLException e) {
                    logger.error("Error closing customer payment connection", e);
                }
            }
        }
        return false;
    }

    public List<SaleInvoice> getPendingInvoicesByCustomer(int customerId) {
        List<SaleInvoice> invoices = new ArrayList<>();
        String sql = "SELECT id, invoice_no, invoice_date, customer_id, net_amount, paid_amount, balance_amount, payment_status, status " +
                "FROM sales_invoice " +
                "WHERE customer_id = ? AND balance_amount > 0 AND status <> 'Cancelled' AND tenant_id = ? " +
                "ORDER BY invoice_date ASC, id ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, customerId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SaleInvoice invoice = new SaleInvoice();
                    invoice.setId(rs.getInt("id"));
                    invoice.setInvoiceNo(rs.getString("invoice_no"));
                    Timestamp invoiceDate = rs.getTimestamp("invoice_date");
                    invoice.setInvoiceDate(invoiceDate != null ? invoiceDate.toLocalDateTime() : null);
                    invoice.setCustomerId(rs.getInt("customer_id"));
                    invoice.setNetAmount(defaultZero(rs.getBigDecimal("net_amount")));
                    invoice.setPaidAmount(defaultZero(rs.getBigDecimal("paid_amount")));
                    invoice.setBalanceAmount(defaultZero(rs.getBigDecimal("balance_amount")));
                    invoice.setPaymentStatus(rs.getString("payment_status"));
                    invoice.setStatus(rs.getString("status"));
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
        BigDecimal storedOutstanding = getCustomerOutstandingBalance(conn, payment.getCustomerId());
        if (storedOutstanding == null) {
            logger.warn("Customer {} not found for payment validation.", payment.getCustomerId());
            return false;
        }

        if (payment.getSalesInvoiceId() != null && payment.getSalesInvoiceId() > 0) {
            return validateInvoicePayment(conn, payment.getCustomerId(), payment.getSalesInvoiceId(), payment.getAmount());
        }

        BigDecimal openInvoiceBalance = getCustomerOpenInvoiceBalance(conn, payment.getCustomerId());
        if (openInvoiceBalance.compareTo(BigDecimal.ZERO) <= 0) {
            logger.warn("Customer {} has no open receivable balance for unallocated payment.", payment.getCustomerId());
            return false;
        }
        if (payment.getAmount().compareTo(openInvoiceBalance) > 0) {
            logger.warn("Customer payment {} exceeds open invoice balance {} for customer {}.",
                    payment.getAmount(), openInvoiceBalance, payment.getCustomerId());
            return false;
        }
        if (storedOutstanding.compareTo(openInvoiceBalance) != 0) {
            logger.info("Customer {} outstanding drift detected. stored={}, openInvoices={}. Payment flow will resync.",
                    payment.getCustomerId(), storedOutstanding, openInvoiceBalance);
        }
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
                return defaultZero(rs.getBigDecimal("credit_balance"));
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
                BigDecimal balance = defaultZero(rs.getBigDecimal("balance_amount"));
                return balance.compareTo(paymentAmount) >= 0;
            }
        }
    }

    private BigDecimal getCustomerOpenInvoiceBalance(Connection conn, int customerId) throws SQLException {
        String sql = "SELECT COALESCE(SUM(balance_amount), 0) FROM sales_invoice " +
                "WHERE customer_id = ? AND balance_amount > 0 AND status <> 'Cancelled' AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, customerId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return defaultZero(rs.getBigDecimal(1));
                }
            }
        }
        return BigDecimal.ZERO;
    }

    private boolean updateSalesInvoiceBalance(Connection conn, int invoiceId, BigDecimal paymentAmount) throws SQLException {
        String sql = "UPDATE sales_invoice SET balance_amount = balance_amount - ?, " +
                "paid_amount = paid_amount + ?, " +
                "payment_status = CASE " +
                "WHEN balance_amount - ? <= 0 THEN 'Paid' " +
                "WHEN paid_amount + ? > 0 THEN 'Partial' " +
                "ELSE 'Pending' END " +
                "WHERE id = ? AND tenant_id = ? AND balance_amount >= ? AND status <> 'Cancelled'";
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

    private boolean allocateAcrossPendingInvoices(Connection conn, int customerId, BigDecimal paymentAmount) throws SQLException {
        String sql = "SELECT id, balance_amount FROM sales_invoice " +
                "WHERE customer_id = ? AND balance_amount > 0 AND status <> 'Cancelled' AND tenant_id = ? " +
                "ORDER BY invoice_date ASC, id ASC";
        BigDecimal remaining = paymentAmount;

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, customerId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next() && remaining.compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal invoiceBalance = defaultZero(rs.getBigDecimal("balance_amount"));
                    if (invoiceBalance.compareTo(BigDecimal.ZERO) <= 0) {
                        continue;
                    }
                    BigDecimal allocation = remaining.min(invoiceBalance);
                    if (!updateSalesInvoiceBalance(conn, rs.getInt("id"), allocation)) {
                        return false;
                    }
                    remaining = remaining.subtract(allocation);
                }
            }
        }

        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            logger.warn("Unable to allocate full customer payment {} for customer {}. Unallocated amount={}",
                    paymentAmount, customerId, remaining);
            return false;
        }
        return true;
    }

    private boolean syncCustomerCreditBalance(Connection conn, int customerId) throws SQLException {
        String sql = "UPDATE customer SET credit_balance = ?, current_balance = ? WHERE id = ? AND tenant_id = ?";
        BigDecimal openInvoiceBalance = getCustomerOpenInvoiceBalance(conn, customerId);
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, openInvoiceBalance);
            ps.setBigDecimal(2, openInvoiceBalance);
            ps.setInt(3, customerId);
            ps.setInt(4, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() > 0;
        }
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
        cp.setId(rs.getInt("id"));
        cp.setReceiptNo(rs.getString("receipt_no"));
        cp.setCustomerId(rs.getInt("customer_id"));
        cp.setCustomerName(rs.getString("customer_name"));
        cp.setPaymentDate(rs.getDate("payment_date").toLocalDate());
        cp.setAmount(rs.getBigDecimal("amount"));
        cp.setPaymentMode(rs.getString("payment_mode"));
        cp.setNotes(rs.getString("notes"));
        cp.setSalesInvoiceId(rs.getInt("sales_invoice_id"));
        if (rs.wasNull()) cp.setSalesInvoiceId(null);
        cp.setSalesInvoiceNo(rs.getString("sales_invoice_no"));
        cp.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
        cp.setTenantId(rs.getInt("tenant_id"));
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

    private BigDecimal defaultZero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
