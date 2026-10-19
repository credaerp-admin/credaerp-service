package com.saitech.pos.dao;

import com.saitech.pos.model.CustomerLedgerEntry;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class CustomerLedgerDAO {
    private static final Logger logger = LoggerFactory.getLogger(CustomerLedgerDAO.class);

    public boolean postEntry(Connection conn, CustomerLedgerEntry entry) throws SQLException {
        // C1 Fix: Acquire row-level lock on the customer to prevent running balance race conditions
        String lockSql = "SELECT id FROM customer WHERE id = ? AND tenant_id = ? FOR UPDATE";
        try (PreparedStatement lockPs = conn.prepareStatement(lockSql)) {
            lockPs.setInt(1, entry.getCustomerId());
            lockPs.setInt(2, TenantContext.getCurrentTenantId());
            lockPs.executeQuery().close();
        }

        String sql = "INSERT INTO customer_ledger (customer_id, transaction_date, transaction_type, reference_id, reference_no, debit_amount, credit_amount, running_balance, notes, tenant_id) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        // Calculate latest running balance
        BigDecimal currentBalance = getCustomerRunningBalance(conn, entry.getCustomerId());
        BigDecimal newBalance = currentBalance.add(entry.getDebitAmount()).subtract(entry.getCreditAmount());
        entry.setRunningBalance(newBalance);

        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, entry.getCustomerId());
            java.time.LocalDate txDate = entry.getTransactionDate() != null ? entry.getTransactionDate() : java.time.LocalDate.now();
            ps.setDate(2, Date.valueOf(txDate));
            ps.setString(3, entry.getTransactionType());
            ps.setObject(4, entry.getReferenceId());
            ps.setString(5, entry.getReferenceNo());
            ps.setBigDecimal(6, entry.getDebitAmount() != null ? entry.getDebitAmount() : BigDecimal.ZERO);
            ps.setBigDecimal(7, entry.getCreditAmount() != null ? entry.getCreditAmount() : BigDecimal.ZERO);
            ps.setBigDecimal(8, entry.getRunningBalance() != null ? entry.getRunningBalance() : BigDecimal.ZERO);
            ps.setString(9, entry.getNotes());
            int tenantId = entry.getTenantId() > 0 ? entry.getTenantId() : TenantContext.getCurrentTenantId();
            ps.setInt(10, tenantId);

            int affected = ps.executeUpdate();
            if (affected > 0) {
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    if (rs.next()) {
                        entry.setId(rs.getInt(1));
                    }
                }
                // SSOT Fix: Atomically sync the denormalized customer balance cache
                // so that customer.credit_balance is always consistent with the ledger.
                // Callers must NOT call CustomerDAO.syncOutstandingBalance() separately.
                syncCustomerBalance(conn, entry.getCustomerId(), newBalance);
                return true;
            }
        }
        return false;
    }

    /**
     * SSOT Fix: Synchronizes the denormalized credit_balance and current_balance
     * columns on the customer row to match the latest running_balance from the ledger.
     * Called automatically after every ledger entry insertion — callers must NOT
     * call CustomerDAO.syncOutstandingBalance() separately.
     */
    private void syncCustomerBalance(Connection conn, int customerId, BigDecimal newBalance) throws SQLException {
        // credit_balance  = full double-entry running balance (can be negative = advance paid)
        // current_balance = outstanding receivable (what the customer still owes us; never < 0)
        BigDecimal receivable = newBalance.max(BigDecimal.ZERO);
        String updateSql = "UPDATE customer SET credit_balance = ?, current_balance = ? WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
            ps.setBigDecimal(1, newBalance);
            ps.setBigDecimal(2, receivable);
            ps.setInt(3, customerId);
            ps.setInt(4, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        }
    }

    public BigDecimal getCustomerRunningBalance(Connection conn, int customerId) throws SQLException {
        String sql = "SELECT running_balance FROM customer_ledger WHERE customer_id = ? AND tenant_id = ? ORDER BY created_at DESC, id DESC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, customerId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return JdbcUtil.safeGetBigDecimal(rs, "running_balance");
                }
            }
        }
        return BigDecimal.ZERO;
    }

    public List<CustomerLedgerEntry> getLedger(int customerId, java.time.LocalDate start, java.time.LocalDate end) {
        List<CustomerLedgerEntry> entries = new ArrayList<>();
        String sql = "SELECT * FROM customer_ledger WHERE customer_id = ? AND tenant_id = ? " +
                     "AND transaction_date >= ? AND transaction_date <= ? " +
                     "ORDER BY transaction_date ASC, created_at ASC, id ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, customerId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            ps.setDate(3, Date.valueOf(start));
            ps.setDate(4, Date.valueOf(end));

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    entries.add(mapResultSetToEntry(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching customer ledger", e);
        }
        return entries;
    }

    private CustomerLedgerEntry mapResultSetToEntry(ResultSet rs) throws SQLException {
        return CustomerLedgerEntry.builder()
                .id(rs.getInt("id"))
                .customerId(rs.getInt("customer_id"))
                .transactionDate(rs.getDate("transaction_date").toLocalDate())
                .transactionType(rs.getString("transaction_type"))
                .referenceId((Integer) rs.getObject("reference_id"))
                .referenceNo(rs.getString("reference_no"))
                .debitAmount(JdbcUtil.safeGetBigDecimal(rs, "debit_amount"))
                .creditAmount(JdbcUtil.safeGetBigDecimal(rs, "credit_amount"))
                .runningBalance(JdbcUtil.safeGetBigDecimal(rs, "running_balance"))
                .notes(rs.getString("notes"))
                .createdAt(rs.getTimestamp("created_at").toLocalDateTime())
                .tenantId(rs.getInt("tenant_id"))
                .build();
    }
}
