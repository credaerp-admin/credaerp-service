package com.saitech.pos.dao;

import com.saitech.pos.model.DayClosure;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DayClosureDAO {
    private static final Logger logger = LoggerFactory.getLogger(DayClosureDAO.class);

    public boolean hasActiveShift() {
        String sql = "SELECT 1 FROM day_closure WHERE status = 'OPEN' AND tenant_id = ? LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            logger.error("Error checking active shift", e);
        }
        return false;
    }

    /**
     * Finds the oldest unclosed shift from a previous date.
     */
    public DayClosure findStaleShift() {
        // A shift is stale if it was started on a previous day and is still OPEN.
        // This is used for reconciliation guidance in the management UI.
        String sql = "SELECT * FROM day_closure WHERE closure_date < CURRENT_DATE AND status = 'OPEN' AND tenant_id = ? ORDER BY closure_date ASC LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    DayClosure closure = new DayClosure();
                    populateClosureFromResultSet(rs, closure);
                    return closure;
                }
            }
        } catch (SQLException e) {
            logger.error("Error finding stale shift", e);
        }
        return null;
    }

    public DayClosure generateClosureSummary(LocalDate date) {
        // 1. Check if there is an active (OPEN) shift for today
        String activeSql = "SELECT * FROM day_closure WHERE closure_date = ? AND status = 'OPEN' AND tenant_id = ? ORDER BY opened_at DESC LIMIT 1";
        DayClosure closure = new DayClosure();
        LocalDate effectiveDate = date != null ? date : LocalDate.now();
        closure.setClosureDate(effectiveDate);
        closure.setOpenedAt(effectiveDate.atStartOfDay());
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(activeSql)) {
            ps.setDate(1, Date.valueOf(effectiveDate));
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    populateClosureFromResultSet(rs, closure);
                } else {
                    // No active shift, check if there was a closed one today
                    String lastClosedSql = "SELECT * FROM day_closure WHERE closure_date = ? AND tenant_id = ? ORDER BY closed_at DESC LIMIT 1";
                    try (PreparedStatement ps2 = conn.prepareStatement(lastClosedSql)) {
                        ps2.setDate(1, Date.valueOf(effectiveDate));
                        ps2.setInt(2, TenantContext.getCurrentTenantId());
                        try (ResultSet rs2 = ps2.executeQuery()) {
                            if (rs2.next()) {
                                populateClosureFromResultSet(rs2, closure);
                                if ("CLOSED".equals(closure.getStatus())) {
                                    // If the last one was closed, we return IT so the UI can show "Closed" 
                                    // and offer "Start New Shift".
                                    return closure; 
                                }
                            }
                        }
                    }
                    // No records for the effective date? Carry forward from the latest prior CLOSED shift.
                    closure.setOpeningBalance(getLatestClosureActualCashOnOrBefore(effectiveDate));
                }
            }
        } catch (SQLException e) {
            logger.error("Error checking day closure status", e);
        }

        // If we reach here, we are working on an OPEN shift or a NEW shift
        // Use opened_at for reconciliation, or today 00:00:00 if new
        LocalDateTime openedAt = closure.getOpenedAt() != null ? closure.getOpenedAt() : effectiveDate.atStartOfDay();
        Timestamp startTime = Timestamp.valueOf(openedAt);
        Timestamp endTime = Timestamp.valueOf(LocalDateTime.now());

        // 2. Fetch expected totals
        BigDecimal systemCash = BigDecimal.ZERO;
        BigDecimal systemUpi = BigDecimal.ZERO;
        BigDecimal systemCard = BigDecimal.ZERO;

        String paymentSql = "SELECT payment_mode, COALESCE(SUM(amount), 0) as total FROM (" +
                "SELECT sip.payment_mode, sip.amount " +
                "FROM sales_invoice_payment sip " +
                "JOIN sales_invoice si ON si.id = sip.sales_invoice_id AND si.tenant_id = sip.tenant_id " +
                "WHERE si.invoice_date >= ? AND si.invoice_date <= ? " +
                "AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled') " +
                "UNION ALL " +
                "SELECT si.payment_mode, si.net_amount AS amount " +
                "FROM sales_invoice si " +
                "WHERE si.invoice_date >= ? AND si.invoice_date <= ? " +
                "AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled') " +
                "AND NOT EXISTS (SELECT 1 FROM sales_invoice_payment sip WHERE sip.sales_invoice_id = si.id AND sip.tenant_id = si.tenant_id) " +
                "UNION ALL " +
                "SELECT payment_mode, advance_amount_paid AS amount " +
                "FROM advance_order " +
                "WHERE created_at >= ? AND created_at <= ? " +
                "AND tenant_id = ? AND advance_amount_paid > 0 " +
                "UNION ALL " +
                "SELECT ao.payment_mode, -ao.advance_amount_paid AS amount " +
                "FROM advance_order ao " +
                "JOIN sales_invoice si ON ao.converted_sale_id = si.id AND ao.tenant_id = si.tenant_id " +
                "WHERE si.invoice_date >= ? AND si.invoice_date <= ? " +
                "AND si.tenant_id = ? AND ao.advance_amount_paid > 0 AND (si.status IS NULL OR si.status != 'Cancelled') " +
                "UNION ALL " +
                "SELECT COALESCE(refund_mode, 'Cash') as payment_mode, -refund_amount AS amount " +
                "FROM sales_return " +
                "WHERE return_date >= ? AND return_date <= ? " +
                "AND tenant_id = ? AND refund_amount > 0 AND refund_mode != 'CREDIT_NOTE' " +
                "UNION ALL " +
                "SELECT CASE WHEN payment_mode = 'Cash' THEN 'Cash' ELSE 'UPI' END AS payment_mode, -advance_amount_paid AS amount " +
                "FROM advance_order " +
                "WHERE refund_date >= ? AND refund_date <= ? " +
                "AND tenant_id = ? AND advance_amount_paid > 0 " +
                "UNION ALL " +
                "SELECT payment_mode, amount " +
                "FROM customer_payment " +
                "WHERE created_at >= ? AND created_at <= ? " +
                "AND tenant_id = ? " +
                "UNION ALL " +
                "SELECT payment_mode, -amount AS amount " +
                "FROM vendor_payment " +
                "WHERE created_at >= ? AND created_at <= ? " +
                "AND tenant_id = ? " +
                ") payment_ledger GROUP BY payment_mode";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(paymentSql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            
            // Set parameters for all UNION branches
            for (int i = 0; i < 8; i++) {
                ps.setTimestamp(i * 3 + 1, startTime);
                ps.setTimestamp(i * 3 + 2, endTime);
                ps.setInt(i * 3 + 3, tenantId);
            }

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String mode = JdbcUtil.safeGetString(rs, "payment_mode");
                    BigDecimal total = JdbcUtil.safeGetBigDecimal(rs, "total");
                    if ("Cash".equalsIgnoreCase(mode)) systemCash = systemCash.add(total);
                    else if ("UPI".equalsIgnoreCase(mode)) systemUpi = systemUpi.add(total);
                    else if ("Card".equalsIgnoreCase(mode)) systemCard = systemCard.add(total);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching payments for shift", e);
        }

        closure.setSystemCash(systemCash);
        closure.setSystemUpi(systemUpi);
        closure.setSystemCard(systemCard);
        closure.setSystemTotalExpected(closure.getOpeningBalance().add(systemCash).add(systemUpi).add(systemCard));

        return closure;
    }

    private void populateClosureFromResultSet(ResultSet rs, DayClosure closure) throws SQLException {
        closure.setId(rs.getInt("id"));
        closure.setStatus(rs.getString("status"));
        closure.setOpenedAt(JdbcUtil.safeGetLocalDateTime(rs, "opened_at"));
        closure.setClosedBy(rs.getInt("closed_by"));
        closure.setClosedAt(JdbcUtil.safeGetLocalDateTime(rs, "closed_at"));
        closure.setOpeningBalance(JdbcUtil.safeGetBigDecimal(rs, "opening_balance"));
        closure.setSystemCash(JdbcUtil.safeGetBigDecimal(rs, "system_cash"));
        closure.setSystemUpi(JdbcUtil.safeGetBigDecimal(rs, "system_upi"));
        closure.setSystemCard(JdbcUtil.safeGetBigDecimal(rs, "system_card"));
        closure.setSystemTotalExpected(JdbcUtil.safeGetBigDecimal(rs, "system_total_expected"));
        closure.setActualCashCounted(JdbcUtil.safeGetBigDecimal(rs, "actual_cash_counted"));
        closure.setCashShortExcess(JdbcUtil.safeGetBigDecimal(rs, "cash_short_excess"));
        closure.setNotes(rs.getString("notes"));
    }

    public BigDecimal getLatestClosureActualCash() {
        return getLatestClosureActualCashOnOrBefore(LocalDate.now());
    }

    public BigDecimal getLatestClosureActualCashOnOrBefore(LocalDate date) {
        LocalDate targetDate = date != null ? date : LocalDate.now();
        String sql = "SELECT actual_cash_counted FROM day_closure WHERE tenant_id = ? " +
                     "AND status = 'CLOSED' AND closure_date <= ? ORDER BY closure_date DESC, id DESC LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setDate(2, Date.valueOf(targetDate));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return JdbcUtil.safeGetBigDecimal(rs, "actual_cash_counted");
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching latest closure cash", e);
        }
        return BigDecimal.ZERO;
    }

    public boolean saveClosure(DayClosure closure, int userId) {
        boolean isUpdate = closure.getId() > 0;
        String sql;
        if (isUpdate) {
            sql = "UPDATE day_closure SET opening_balance = ?, system_cash = ?, system_upi = ?, system_card = ?, " +
                  "system_total_expected = ?, actual_cash_counted = ?, cash_short_excess = ?, notes = ?, " +
                  "closed_by = ?, closed_at = ?, status = ? WHERE id = ? AND tenant_id = ?";
        } else {
            sql = "INSERT INTO day_closure (closure_date, closed_by, opening_balance, " +
                  "system_cash, system_upi, system_card, system_total_expected, actual_cash_counted, " +
                  "cash_short_excess, notes, tenant_id, status, opened_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        }
                
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            
            if (isUpdate) {
                ps.setBigDecimal(1, closure.getOpeningBalance());
                ps.setBigDecimal(2, closure.getSystemCash());
                ps.setBigDecimal(3, closure.getSystemUpi());
                ps.setBigDecimal(4, closure.getSystemCard());
                ps.setBigDecimal(5, closure.getSystemTotalExpected());
                ps.setBigDecimal(6, closure.getActualCashCounted());
                ps.setBigDecimal(7, closure.getCashShortExcess());
                ps.setString(8, closure.getNotes());
                ps.setInt(9, userId);
                ps.setTimestamp(10, Timestamp.valueOf(LocalDateTime.now()));
                ps.setString(11, closure.getStatus());
                ps.setInt(12, closure.getId());
                ps.setInt(13, TenantContext.getCurrentTenantId());
            } else {
                ps.setDate(1, Date.valueOf(closure.getClosureDate()));
                ps.setInt(2, userId);
                ps.setBigDecimal(3, closure.getOpeningBalance());
                ps.setBigDecimal(4, closure.getSystemCash());
                ps.setBigDecimal(5, closure.getSystemUpi());
                ps.setBigDecimal(6, closure.getSystemCard());
                ps.setBigDecimal(7, closure.getSystemTotalExpected());
                ps.setBigDecimal(8, closure.getActualCashCounted());
                ps.setBigDecimal(9, closure.getCashShortExcess());
                ps.setString(10, closure.getNotes());
                ps.setInt(11, TenantContext.getCurrentTenantId());
                ps.setString(12, closure.getStatus());
                ps.setTimestamp(13, Timestamp.valueOf(closure.getOpenedAt()));
            }
            
            if (ps.executeUpdate() > 0) {
                if (!isUpdate) {
                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        if (rs.next()) {
                            closure.setId(rs.getInt(1));
                        }
                    }
                }
                new AuditDAO().log(conn, "day_closure", closure.getId(), isUpdate ? "UPDATE" : "INSERT", 
                    "Shift " + closure.getStatus() + " for " + closure.getClosureDate());
                return true;
            }
        } catch (SQLException e) {
            logger.error("Error saving day closure", e);
        }
        return false;
    }
}
