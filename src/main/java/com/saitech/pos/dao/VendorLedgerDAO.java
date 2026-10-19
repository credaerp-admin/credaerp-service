package com.saitech.pos.dao;

import com.saitech.pos.model.VendorLedgerEntry;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

public class VendorLedgerDAO {
    private static final Logger logger = LoggerFactory.getLogger(VendorLedgerDAO.class);

    public boolean postEntry(Connection conn, VendorLedgerEntry entry) throws SQLException {
        String sql = "INSERT INTO vendor_ledger (tenant_id, vendor_id, transaction_date, transaction_type, reference_id, reference_no, debit_amount, credit_amount, notes, created_by) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = entry.getTenantId() > 0 ? entry.getTenantId() : TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setInt(2, entry.getVendorId());
            java.time.LocalDate txDate = entry.getTransactionDate() != null ? entry.getTransactionDate() : java.time.LocalDate.now();
            ps.setDate(3, Date.valueOf(txDate));
            ps.setString(4, entry.getTransactionType());
            if (entry.getReferenceId() != null) ps.setInt(5, entry.getReferenceId()); else ps.setNull(5, Types.INTEGER);
            ps.setString(6, entry.getReferenceNo());
            ps.setBigDecimal(7, entry.getDebitAmount() != null ? entry.getDebitAmount() : BigDecimal.ZERO);
            ps.setBigDecimal(8, entry.getCreditAmount() != null ? entry.getCreditAmount() : BigDecimal.ZERO);
            ps.setString(9, entry.getNotes());
            if (entry.getCreatedBy() != null) ps.setInt(10, entry.getCreatedBy()); else ps.setNull(10, Types.INTEGER);

            int affected = ps.executeUpdate();
            if (affected > 0) {
                return updateRunningBalances(conn, entry.getVendorId());
            }
        }
        return false;
    }

    private boolean updateRunningBalances(Connection conn, int vendorId) throws SQLException {
        // Recalculate running balance for this vendor
        // Note: In high volume, this might be slow, but for single vendor it's usually fast.
        // For enterprise, we usually maintain it incrementally, but a full recalculation ensures accuracy.
        String sql = "WITH balances AS (" +
                     "  SELECT id, SUM(credit_amount - debit_amount) OVER (PARTITION BY vendor_id ORDER BY transaction_date, id) as bal " +
                     "  FROM vendor_ledger WHERE vendor_id = ? AND tenant_id = ?" +
                     ") " +
                     "UPDATE vendor_ledger SET running_balance = balances.bal " +
                     "FROM balances WHERE vendor_ledger.id = balances.id";
        
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, vendorId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        }
        return true;
    }

    public List<VendorLedgerEntry> getLedger(int vendorId, java.time.LocalDate start, java.time.LocalDate end) {
        List<VendorLedgerEntry> entries = new ArrayList<>();
        String sql = "SELECT * FROM vendor_ledger WHERE vendor_id = ? AND tenant_id = ? " +
                     "AND transaction_date >= ? AND transaction_date <= ? " +
                     "ORDER BY transaction_date ASC, id ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, vendorId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            ps.setDate(3, Date.valueOf(start));
            ps.setDate(4, Date.valueOf(end));

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    entries.add(mapResultSet(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching vendor ledger", e);
        }
        return entries;
    }

    public BigDecimal getClosingBalance(int vendorId) {
        String sql = "SELECT running_balance FROM vendor_ledger WHERE vendor_id = ? AND tenant_id = ? " +
                     "ORDER BY transaction_date DESC, id DESC LIMIT 1";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, vendorId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return JdbcUtil.safeGetBigDecimal(rs, 1);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching closing balance", e);
        }
        return BigDecimal.ZERO;
    }

    private VendorLedgerEntry mapResultSet(ResultSet rs) throws SQLException {
        VendorLedgerEntry entry = new VendorLedgerEntry();
        entry.setId(rs.getInt("id"));
        entry.setVendorId(rs.getInt("vendor_id"));
        entry.setTransactionDate(rs.getDate("transaction_date").toLocalDate());
        entry.setTransactionType(rs.getString("transaction_type"));
        entry.setReferenceId(JdbcUtil.safeGetInt(rs, "reference_id"));
        entry.setReferenceNo(rs.getString("reference_no"));
        entry.setDebitAmount(JdbcUtil.safeGetBigDecimal(rs, "debit_amount"));
        entry.setCreditAmount(JdbcUtil.safeGetBigDecimal(rs, "credit_amount"));
        entry.setRunningBalance(JdbcUtil.safeGetBigDecimal(rs, "running_balance"));
        entry.setNotes(rs.getString("notes"));
        entry.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
        return entry;
    }
}
