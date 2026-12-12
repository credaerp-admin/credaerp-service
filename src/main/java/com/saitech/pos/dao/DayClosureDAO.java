package com.saitech.pos.dao;

import com.saitech.pos.model.DayClosure;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.DrCheckpointService;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.OwnerReportSettings;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DayClosureDAO {
    private static final Logger logger = LoggerFactory.getLogger(DayClosureDAO.class);

    public static LocalDate getBusinessDate() {
        return LocalDateTime.now().minusHours(6).toLocalDate();
    }

    /**
     * Checks if Day Closure / Shift management is enforced for the current tenant.
     * When false (default), Day Closure is optional and billing/purchasing/returns
     * are never blocked by till status.
     */
    public static boolean isDayClosureEnforced() {
        try {
            com.saitech.pos.model.CompanySettings settings = CompanySettingsDAO.getCachedSettings();
            return settings != null && settings.isDayClosureEnforced();
        } catch (Exception e) {
            logger.debug("Could not determine day closure enforcement setting: {}", e.getMessage());
            return false;
        }
    }

    public boolean hasActiveShift() {
        if (!isDayClosureEnforced()) {
            return true;
        }
        String sql = "SELECT 1 FROM day_closure WHERE UPPER(status) = 'OPEN' AND closure_date = (CURRENT_TIMESTAMP - INTERVAL '6 hours')::DATE AND tenant_id = ? LIMIT 1";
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

    public boolean hasStaleOpenShift() {
        if (!isDayClosureEnforced()) {
            return false;
        }
        return findStaleShift() != null;
    }

    /**
     * Message shown when billing/purchase is blocked due to shift state.
     */
    public String getTransactionBlockMessage() {
        if (!isDayClosureEnforced()) {
            return "";
        }
        DayClosure stale = findStaleShift();
        if (stale != null) {
            return "An unclosed shift from " + stale.getClosureDate()
                    + " must be closed before new transactions.\n\n"
                    + "Go to: Day Closure (EOD) in the sidebar, close that shift, then start today's shift.";
        }
        if (!hasActiveShift()) {
            return "Today's shift has not been started (till is closed).\n\n"
                    + "Go to: Day Closure (EOD) → Start Shift before billing or purchasing.";
        }
        return "";
    }

    /**
     * Finds the oldest unclosed shift from a previous date.
     */
    public DayClosure findStaleShift() {
        if (!isDayClosureEnforced()) {
            return null;
        }
        // A shift is stale if it was started on a previous business day and is still OPEN.
        // This is used for reconciliation guidance in the management UI.
        String sql = "SELECT * FROM day_closure WHERE closure_date < (CURRENT_TIMESTAMP - INTERVAL '6 hours')::DATE AND UPPER(status) = 'OPEN' AND tenant_id = ? ORDER BY closure_date ASC LIMIT 1";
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

    public DayClosure getClosureById(int id) {
        String sql = "SELECT * FROM day_closure WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    DayClosure closure = new DayClosure();
                    populateClosureFromResultSet(rs, closure);
                    return closure;
                }
            }
        } catch (SQLException e) {
            logger.error("Error finding closure by id: {}", id, e);
        }
        return null;
    }

    public java.util.List<DayClosure> getRecentClosures(int limit) {
        java.util.List<DayClosure> closures = new java.util.ArrayList<>();
        String sql = "SELECT dc.*, u.full_name AS closed_by_name FROM day_closure dc " +
                "LEFT JOIN app_user u ON dc.closed_by = u.id " +
                "WHERE dc.tenant_id = ? ORDER BY dc.closure_date DESC, dc.id DESC LIMIT ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    DayClosure closure = new DayClosure();
                    populateClosureFromResultSet(rs, closure);
                    closure.setClosedByName(JdbcUtil.safeGetString(rs, "closed_by_name"));
                    closures.add(closure);
                }
            }
        } catch (SQLException e) {
            logger.error("Error finding recent closures", e);
        }
        return closures;
    }

    /**
     * Returns true if a CLOSED shift record exists for the given date.
     * Standalone overload — opens its own connection. Safe for non-transactional callers.
     */
    public boolean isDateClosed(LocalDate date) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return isDateClosed(conn, date);
        } catch (SQLException e) {
            logger.error("Error checking if date is closed", e);
        }
        return false;
    }

    /**
     * Connection-propagating overload.
     * Uses the caller's existing transaction connection to avoid opening a second connection.
     * Must be used by any method that already has an active transaction.
     */
    public boolean isDateClosed(Connection conn, LocalDate date) throws SQLException {
        // First check if there is an OPEN shift for this date
        String openSql = "SELECT 1 FROM day_closure WHERE closure_date = ? AND UPPER(status) = 'OPEN' AND tenant_id = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(openSql)) {
            ps.setDate(1, Date.valueOf(date));
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return false; // There is an open shift, so the date is NOT closed
                }
            }
        }

        // If no open shift exists, check if a CLOSED shift exists
        String closedSql = "SELECT 1 FROM day_closure WHERE closure_date = ? AND UPPER(status) = 'CLOSED' AND tenant_id = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(closedSql)) {
            ps.setDate(1, Date.valueOf(date));
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /**
     * Returns counts of business items that should be resolved before closing:
     * held_sales, pending advance_orders.
     * Used by the pre-flight validation in DayClosureController.
     */
    public PendingItemCounts getPendingItemCounts() {
        int heldSales = 0;
        int pendingAdvanceOrders = 0;
        int tenantId = TenantContext.getCurrentTenantId();
        String heldSql = "SELECT COUNT(*) FROM held_sale WHERE tenant_id = ?";
        String advSql  = "SELECT COUNT(*) FROM advance_order WHERE tenant_id = ? AND status IN ('ACTIVE','READY')";
        try (Connection conn = DatabaseUtil.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(heldSql)) {
                ps.setInt(1, tenantId);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) heldSales = rs.getInt(1); }
            }
            try (PreparedStatement ps = conn.prepareStatement(advSql)) {
                ps.setInt(1, tenantId);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) pendingAdvanceOrders = rs.getInt(1); }
            }
        } catch (SQLException e) {
            logger.error("Error fetching pending item counts for pre-flight check", e);
        }
        return new PendingItemCounts(heldSales, pendingAdvanceOrders);
    }

    /** Immutable value object for pre-flight check results. */
    public record PendingItemCounts(int heldSales, int pendingAdvanceOrders) {
        public boolean hasIssues() { return heldSales > 0 || pendingAdvanceOrders > 0; }
    }

    public DayClosure generateClosureSummary(LocalDate date) {
        // 1. Check if there is an active (OPEN) shift for today
        String activeSql = "SELECT * FROM day_closure WHERE closure_date = ? AND UPPER(status) = 'OPEN' AND tenant_id = ? ORDER BY opened_at DESC LIMIT 1";
        DayClosure closure = new DayClosure();
        LocalDate effectiveDate = date != null ? date : getBusinessDate();
        closure.setClosureDate(effectiveDate);
        closure.setOpenedAt(effectiveDate.atStartOfDay());
        
        String paymentSql = "SELECT source_kind, payment_mode, COALESCE(SUM(amount), 0) as total FROM (" +
                "SELECT 'POS_COLLECTION' AS source_kind, sip.payment_mode, sip.amount " +
                "FROM sales_invoice_payment sip " +
                "JOIN sales_invoice si ON si.id = sip.sales_invoice_id AND si.tenant_id = sip.tenant_id " +
                "WHERE si.invoice_date >= ? AND si.invoice_date <= ? " +
                "AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled') " +
                "AND UPPER(REPLACE(COALESCE(sip.payment_mode, ''), ' ', '_')) NOT IN ('CREDIT', 'CREDIT_NOTE', 'ADVANCE', 'ADVANCE_ORDER') " +
                "UNION ALL " +
                "SELECT 'CREDIT_BILLED' AS source_kind, sip.payment_mode, sip.amount " +
                "FROM sales_invoice_payment sip " +
                "JOIN sales_invoice si ON si.id = sip.sales_invoice_id AND si.tenant_id = sip.tenant_id " +
                "WHERE si.invoice_date >= ? AND si.invoice_date <= ? " +
                "AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled') " +
                "AND UPPER(REPLACE(COALESCE(sip.payment_mode, ''), ' ', '_')) = 'CREDIT' " +
                "UNION ALL " +
                "SELECT CASE WHEN UPPER(REPLACE(COALESCE(si.payment_mode, ''), ' ', '_')) = 'CREDIT' THEN 'CREDIT_BILLED' ELSE 'POS_COLLECTION' END AS source_kind, " +
                "si.payment_mode, si.net_amount AS amount " +
                "FROM sales_invoice si " +
                "WHERE si.invoice_date >= ? AND si.invoice_date <= ? " +
                "AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled') " +
                "AND UPPER(REPLACE(COALESCE(si.payment_mode, ''), ' ', '_')) NOT IN ('CREDIT_NOTE', 'ADVANCE', 'ADVANCE_ORDER') " +
                "AND NOT EXISTS (SELECT 1 FROM sales_invoice_payment sip WHERE sip.sales_invoice_id = si.id AND sip.tenant_id = si.tenant_id) " +
                "UNION ALL " +
                "SELECT 'POS_COLLECTION' AS source_kind, payment_mode, advance_amount_paid AS amount " +
                "FROM advance_order " +
                "WHERE created_at >= ? AND created_at <= ? " +
                "AND tenant_id = ? AND advance_amount_paid > 0 " +
                "UNION ALL " +
                "SELECT 'POS_COLLECTION' AS source_kind, ao.payment_mode, -ao.advance_amount_paid AS amount " +
                "FROM advance_order ao " +
                "JOIN sales_invoice si ON ao.converted_sale_id = si.id AND ao.tenant_id = si.tenant_id " +
                "WHERE si.invoice_date >= ? AND si.invoice_date <= ? " +
                "AND si.tenant_id = ? AND ao.advance_amount_paid > 0 AND (si.status IS NULL OR si.status != 'Cancelled') " +
                "AND NOT EXISTS (SELECT 1 FROM sales_invoice_payment sip " +
                "WHERE sip.sales_invoice_id = si.id AND sip.tenant_id = si.tenant_id " +
                "AND UPPER(REPLACE(COALESCE(sip.payment_mode, ''), ' ', '_')) IN ('ADVANCE', 'ADVANCE_ORDER')) " +
                "UNION ALL " +
                "SELECT 'POS_COLLECTION' AS source_kind, COALESCE(refund_mode, 'Cash') as payment_mode, -refund_amount AS amount " +
                "FROM sales_return " +
                "WHERE return_date >= ? AND return_date <= ? " +
                "AND tenant_id = ? AND refund_amount > 0 AND refund_mode != 'CREDIT_NOTE' " +
                "UNION ALL " +
                "SELECT 'POS_COLLECTION' AS source_kind, refund_mode AS payment_mode, -amount AS amount " +
                "FROM advance_order_refund " +
                "WHERE refund_date >= ? AND refund_date <= ? " +
                "AND tenant_id = ? AND amount > 0 " +
                "UNION ALL " +
                "SELECT 'CREDIT_RECOVERY' AS source_kind, COALESCE(payment_mode, 'Cash') AS payment_mode, amount " +
                "FROM customer_payment " +
                "WHERE tenant_id = ? " +
                "AND UPPER(COALESCE(payment_mode, 'Cash')) NOT IN ('CREDIT', 'CREDIT_NOTE') " +
                "AND ((created_at >= ? AND created_at <= ? AND payment_date = ?) " +
                "     OR (payment_date = ? AND created_at::date <> payment_date)) " +
                "UNION ALL " +
                "SELECT 'VENDOR_PAYOUT' AS source_kind, payment_mode, -amount AS amount " +
                "FROM vendor_payment " +
                "WHERE created_at >= ? AND created_at <= ? " +
                "AND tenant_id = ? " +
                ") payment_ledger GROUP BY source_kind, payment_mode";

        String financialSql = "SELECT " +
            "(SELECT COUNT(*) FROM sales_invoice WHERE invoice_date >= ? AND invoice_date <= ? AND tenant_id = ? AND (status IS NULL OR status != 'Cancelled')) as s_count, " +
            "(SELECT SUM(net_amount) FROM sales_invoice WHERE invoice_date >= ? AND invoice_date <= ? AND tenant_id = ? AND (status IS NULL OR status != 'Cancelled')) as s_value, " +
            "(SELECT COUNT(*) FROM sales_return WHERE return_date >= ? AND return_date <= ? AND tenant_id = ?) as r_count, " +
            "(SELECT SUM(net_amount) FROM sales_return WHERE return_date >= ? AND return_date <= ? AND tenant_id = ?) as r_value, " +
            "(SELECT SUM(cgst_amount) FROM sales_invoice WHERE invoice_date >= ? AND invoice_date <= ? AND tenant_id = ? AND (status IS NULL OR status != 'Cancelled')) as s_cgst, " +
            "(SELECT SUM(sgst_amount) FROM sales_invoice WHERE invoice_date >= ? AND invoice_date <= ? AND tenant_id = ? AND (status IS NULL OR status != 'Cancelled')) as s_sgst, " +
            "(SELECT SUM(igst_amount) FROM sales_invoice WHERE invoice_date >= ? AND invoice_date <= ? AND tenant_id = ? AND (status IS NULL OR status != 'Cancelled')) as s_igst, " +
            "(SELECT SUM(cgst_amount) FROM sales_return WHERE return_date >= ? AND return_date <= ? AND tenant_id = ?) as r_cgst, " +
            "(SELECT SUM(sgst_amount) FROM sales_return WHERE return_date >= ? AND return_date <= ? AND tenant_id = ?) as r_sgst, " +
            "(SELECT SUM(igst_amount) FROM sales_return WHERE return_date >= ? AND return_date <= ? AND tenant_id = ?) as r_igst, " +
            "(SELECT COALESCE(SUM(current_balance), 0) FROM customer WHERE tenant_id = ?) as out_rec, " +
            "(SELECT COALESCE(SUM(outstanding_balance), 0) FROM vendor WHERE tenant_id = ?) as out_pay";

        String profitSql = "SELECT SUM(profit) as total_profit FROM (" +
            "SELECT (si.taxable_value - (((((COALESCE(si.quantity, 0) + COALESCE(si.free_quantity, 0)) * COALESCE(si.unit_ratio, 1)) + COALESCE(si.loose_quantity, 0))::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0)) * COALESCE(NULLIF(si.purchase_rate_at_sale, 0), NULLIF(si.purchase_rate, 0), (SELECT ib.purchase_rate FROM item_batch ib WHERE ib.id = si.batch_id), (SELECT i.purchase_rate FROM item i WHERE i.id = si.item_id), 0))) as profit " +
            "FROM sales_item si JOIN sales_invoice sinv ON si.sales_id = sinv.id AND si.tenant_id = sinv.tenant_id " +
            "WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? AND sinv.tenant_id = ? AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
            "UNION ALL " +
            "SELECT -(sri.taxable_value - (((((COALESCE(sri.quantity, 0) + COALESCE(sri.free_quantity, 0)) * COALESCE(sri.unit_ratio, si.unit_ratio, 1)) + COALESCE(sri.loose_quantity, 0))::numeric / NULLIF(COALESCE(sri.unit_ratio, si.unit_ratio, 1), 0)) * COALESCE(NULLIF(si.purchase_rate_at_sale, 0), NULLIF(si.purchase_rate, 0), (SELECT ib.purchase_rate FROM item_batch ib WHERE ib.id = si.batch_id), (SELECT i.purchase_rate FROM item i WHERE i.id = si.item_id), 0))) as profit " +
            "FROM sales_return_item sri JOIN sales_return sr ON sri.return_id = sr.id AND sri.tenant_id = sr.tenant_id " +
            "JOIN sales_item si ON sri.sales_item_id = si.id AND sri.tenant_id = si.tenant_id " +
            "WHERE sr.return_date >= ? AND sr.return_date <= ? AND sr.tenant_id = ?" +
            ") p";

        String glFailuresSql = "SELECT COUNT(*) FROM gl_posting_failure WHERE tenant_id = ? AND resolved = FALSE";

        try (Connection conn = DatabaseUtil.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(activeSql)) {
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
                                        return closure; 
                                    }
                                }
                            }
                        }
                        closure.setOpeningBalance(getLatestClosureActualCashOnOrBefore(conn, effectiveDate));
                    }
                }
            }

            LocalDateTime openedAt = closure.getOpenedAt() != null ? closure.getOpenedAt() : effectiveDate.atStartOfDay();
            Timestamp startTime = Timestamp.valueOf(openedAt);
            Timestamp endTime = Timestamp.valueOf(LocalDateTime.now());

            BigDecimal systemCash = BigDecimal.ZERO;
            BigDecimal systemUpi = BigDecimal.ZERO;
            BigDecimal systemCard = BigDecimal.ZERO;
            BigDecimal systemBankTransfer = BigDecimal.ZERO;
            BigDecimal systemCredit = BigDecimal.ZERO;
            BigDecimal systemOther = BigDecimal.ZERO;
            BigDecimal creditCollectedCash = BigDecimal.ZERO;
            BigDecimal creditCollectedTotal = BigDecimal.ZERO;

            try (PreparedStatement ps = conn.prepareStatement(paymentSql)) {
                int tenantId = TenantContext.getCurrentTenantId();
                int idx = 1;
                for (int i = 0; i < 7; i++) {
                    ps.setTimestamp(idx++, startTime);
                    ps.setTimestamp(idx++, endTime);
                    ps.setInt(idx++, tenantId);
                }
                // CREDIT_RECOVERY (customer_payment)
                ps.setInt(idx++, tenantId);
                ps.setTimestamp(idx++, startTime);
                ps.setTimestamp(idx++, endTime);
                ps.setDate(idx++, Date.valueOf(effectiveDate));
                ps.setDate(idx++, Date.valueOf(effectiveDate));
                // VENDOR_PAYOUT
                ps.setTimestamp(idx++, startTime);
                ps.setTimestamp(idx++, endTime);
                ps.setInt(idx++, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String sourceKind = JdbcUtil.safeGetString(rs, "source_kind");
                        String mode = JdbcUtil.safeGetString(rs, "payment_mode");
                        BigDecimal total = JdbcUtil.safeGetBigDecimal(rs, "total");
                        String normalizedMode = normalizePaymentMode(mode);
                        if ("CREDIT_BILLED".equals(sourceKind)) {
                            systemCredit = systemCredit.add(total);
                            continue;
                        }
                        if ("CREDIT_RECOVERY".equals(sourceKind)) {
                            creditCollectedTotal = creditCollectedTotal.add(total);
                            if ("Cash".equals(normalizedMode)) {
                                creditCollectedCash = creditCollectedCash.add(total);
                            }
                        }
                        if ("Cash".equals(normalizedMode)) {
                            systemCash = systemCash.add(total);
                        } else if ("UPI".equals(normalizedMode)) {
                            systemUpi = systemUpi.add(total);
                        } else if ("Card".equals(normalizedMode)) {
                            systemCard = systemCard.add(total);
                        } else if ("Bank Transfer".equals(normalizedMode)) {
                            systemBankTransfer = systemBankTransfer.add(total);
                        } else if ("Credit".equals(normalizedMode)) {
                            systemCredit = systemCredit.add(total);
                        } else {
                            systemOther = systemOther.add(total);
                        }
                    }
                }
            }

            // Query Cash Movements (Withdrawals / Float Additions) for the shift period
            BigDecimal cashWithdrawn = BigDecimal.ZERO;
            BigDecimal cashIn = BigDecimal.ZERO;
            String cashMovSql = "SELECT " +
                    "COALESCE(SUM(CASE WHEN movement_type = 'CASH_OUT' THEN amount ELSE 0 END), 0) as total_out, " +
                    "COALESCE(SUM(CASE WHEN movement_type = 'CASH_IN' THEN amount ELSE 0 END), 0) as total_in " +
                    "FROM cash_movement " +
                    "WHERE tenant_id = ? AND (" +
                    "    (day_closure_id IS NOT NULL AND day_closure_id = ?) " +
                    "    OR (day_closure_id IS NULL AND movement_date = ?)" +
                    ")";
            try (PreparedStatement ps = conn.prepareStatement(cashMovSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                ps.setInt(2, closure.getId() > 0 ? closure.getId() : -1);
                ps.setDate(3, Date.valueOf(effectiveDate));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        cashWithdrawn = JdbcUtil.safeGetBigDecimal(rs, "total_out");
                        cashIn = JdbcUtil.safeGetBigDecimal(rs, "total_in");
                    }
                }
            }

            closure.setCashWithdrawn(cashWithdrawn);
            closure.setCashIn(cashIn);
            closure.setSystemCash(systemCash);
            closure.setSystemUpi(systemUpi);
            closure.setSystemCard(systemCard);
            closure.setSystemBankTransfer(systemBankTransfer);
            closure.setSystemCredit(systemCredit);
            closure.setSystemOther(systemOther);
            closure.setCreditCollectedCash(creditCollectedCash);
            closure.setCreditCollectedTotal(creditCollectedTotal);
            // System Total Expected = Opening + Net Cash (incl. credit recoveries) - Withdrawn + Cash In + Digital Collections
            // Note: unpaid Credit sales (systemCredit) are tracked separately and NOT counted as collected till funds.
            closure.setSystemTotalExpected(closure.getOpeningBalance()
                    .add(systemCash)
                    .subtract(cashWithdrawn)
                    .add(cashIn)
                    .add(systemUpi)
                    .add(systemCard)
                    .add(systemBankTransfer)
                    .add(systemOther));

            try (PreparedStatement ps = conn.prepareStatement(financialSql)) {
                int tenantId = TenantContext.getCurrentTenantId();
                for (int i = 0; i < 10; i++) {
                    ps.setTimestamp(i * 3 + 1, startTime);
                    ps.setTimestamp(i * 3 + 2, endTime);
                    ps.setInt(i * 3 + 3, tenantId);
                }
                ps.setInt(31, tenantId);
                ps.setInt(32, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        closure.setSalesCount(rs.getInt("s_count"));
                        closure.setSalesValue(JdbcUtil.safeGetBigDecimal(rs, "s_value"));
                        closure.setReturnsCount(rs.getInt("r_count"));
                        closure.setReturnsValue(JdbcUtil.safeGetBigDecimal(rs, "r_value"));
                        BigDecimal sCgst = JdbcUtil.safeGetBigDecimal(rs, "s_cgst");
                        BigDecimal sSgst = JdbcUtil.safeGetBigDecimal(rs, "s_sgst");
                        BigDecimal sIgst = JdbcUtil.safeGetBigDecimal(rs, "s_igst");
                        BigDecimal rCgst = JdbcUtil.safeGetBigDecimal(rs, "r_cgst");
                        BigDecimal rSgst = JdbcUtil.safeGetBigDecimal(rs, "r_sgst");
                        BigDecimal rIgst = JdbcUtil.safeGetBigDecimal(rs, "r_igst");
                        closure.setTotalCgst(sCgst.subtract(rCgst));
                        closure.setTotalSgst(sSgst.subtract(rSgst));
                        closure.setTotalIgst(sIgst.subtract(rIgst));
                        closure.setOutstandingReceivables(JdbcUtil.safeGetBigDecimal(rs, "out_rec"));
                        closure.setOutstandingPayables(JdbcUtil.safeGetBigDecimal(rs, "out_pay"));
                    }
                }
            }

            try (PreparedStatement ps = conn.prepareStatement(profitSql)) {
                int tenantId = TenantContext.getCurrentTenantId();
                ps.setTimestamp(1, startTime);
                ps.setTimestamp(2, endTime);
                ps.setInt(3, tenantId);
                ps.setTimestamp(4, startTime);
                ps.setTimestamp(5, endTime);
                ps.setInt(6, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        closure.setGrossProfit(JdbcUtil.safeGetBigDecimal(rs, "total_profit"));
                    }
                }
            }

            try (PreparedStatement ps = conn.prepareStatement(glFailuresSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        closure.setUnresolvedGlFailures(rs.getInt(1));
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating day closure summary", e);
        }

        return closure;
    }

    public BigDecimal classifyPaymentModeAmount(String paymentMode, BigDecimal amount) {
        String normalizedMode = normalizePaymentMode(paymentMode);
        return amount != null ? amount : BigDecimal.ZERO;
    }

    private String normalizePaymentMode(String paymentMode) {
        if (paymentMode == null || paymentMode.isBlank()) {
            return "Other";
        }

        String normalized = paymentMode.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        if (normalized.contains("cash")) {
            return "Cash";
        }
        if (normalized.contains("upi")) {
            return "UPI";
        }
        if (normalized.contains("card")) {
            return "Card";
        }
        if (normalized.contains("bank") || normalized.contains("netbanking") || normalized.contains("cheque")) {
            return "Bank Transfer";
        }
        if (normalized.contains("credit") || normalized.contains("receivable") || normalized.contains("outstanding")) {
            return "Credit";
        }
        return "Other";
    }

    private void populateClosureFromResultSet(ResultSet rs, DayClosure closure) throws SQLException {
        closure.setId(rs.getInt("id"));
        closure.setClosureDate(JdbcUtil.safeGetLocalDate(rs, "closure_date"));
        closure.setStatus(rs.getString("status"));
        closure.setOpenedAt(JdbcUtil.safeGetLocalDateTime(rs, "opened_at"));
        closure.setClosedBy(rs.getInt("closed_by"));
        closure.setClosedAt(JdbcUtil.safeGetLocalDateTime(rs, "closed_at"));
        closure.setOpeningBalance(JdbcUtil.safeGetBigDecimal(rs, "opening_balance"));
        closure.setSystemCash(JdbcUtil.safeGetBigDecimal(rs, "system_cash"));
        closure.setSystemUpi(JdbcUtil.safeGetBigDecimal(rs, "system_upi"));
        closure.setSystemCard(JdbcUtil.safeGetBigDecimal(rs, "system_card"));
        closure.setSystemBankTransfer(JdbcUtil.safeGetBigDecimal(rs, "system_bank_transfer"));
        closure.setSystemCredit(JdbcUtil.safeGetBigDecimal(rs, "system_credit"));
        closure.setSystemOther(JdbcUtil.safeGetBigDecimal(rs, "system_other"));
        closure.setSystemTotalExpected(JdbcUtil.safeGetBigDecimal(rs, "system_total_expected"));
        closure.setActualCashCounted(JdbcUtil.safeGetBigDecimal(rs, "actual_cash_counted"));
        closure.setCashShortExcess(JdbcUtil.safeGetBigDecimal(rs, "cash_short_excess"));
        closure.setCashWithdrawn(JdbcUtil.safeGetBigDecimal(rs, "cash_withdrawn"));
        closure.setCashIn(JdbcUtil.safeGetBigDecimal(rs, "cash_in"));
        closure.setNotes(rs.getString("notes"));
        
        // Phase 2 fields
        closure.setSalesCount(rs.getInt("sales_count"));
        closure.setSalesValue(JdbcUtil.safeGetBigDecimal(rs, "sales_value"));
        closure.setReturnsCount(rs.getInt("returns_count"));
        closure.setReturnsValue(JdbcUtil.safeGetBigDecimal(rs, "returns_value"));
        closure.setTotalCgst(JdbcUtil.safeGetBigDecimal(rs, "total_cgst"));
        closure.setTotalSgst(JdbcUtil.safeGetBigDecimal(rs, "total_sgst"));
        closure.setTotalIgst(JdbcUtil.safeGetBigDecimal(rs, "total_igst"));
        closure.setOutstandingReceivables(JdbcUtil.safeGetBigDecimal(rs, "outstanding_receivables"));
        closure.setOutstandingPayables(JdbcUtil.safeGetBigDecimal(rs, "outstanding_payables"));
        closure.setGrossProfit(JdbcUtil.safeGetBigDecimal(rs, "gross_profit"));
        closure.setTerminalId((Integer) rs.getObject("terminal_id"));
        closure.setDenominationJson(rs.getString("denomination_json"));
    }

    public BigDecimal getLatestClosureActualCash() {
        return getLatestClosureActualCashOnOrBefore(LocalDate.now());
    }

    public BigDecimal getLatestClosureActualCashOnOrBefore(LocalDate date) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return getLatestClosureActualCashOnOrBefore(conn, date);
        } catch (SQLException e) {
            logger.error("Error fetching latest closure cash", e);
        }
        return BigDecimal.ZERO;
    }

    public BigDecimal getLatestClosureActualCashOnOrBefore(Connection conn, LocalDate date) {
        LocalDate targetDate = date != null ? date : LocalDate.now();
        String sql = "SELECT actual_cash_counted FROM day_closure WHERE tenant_id = ? " +
                     "AND status = 'CLOSED' AND closure_date <= ? ORDER BY closure_date DESC, id DESC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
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

    /**
     * Atomically saves a closure record and its audit trail in a single DB transaction.
     * If either the save or the audit write fails, the entire operation is rolled back,
     * preventing the system from entering a partial-closure state.
     */
    public boolean saveClosure(DayClosure closure, int userId) {
        if (closure == null || closure.getClosureDate() == null) {
            logger.error("Refusing to save day closure without a closure date");
            return false;
        }
        if (!"OPEN".equals(closure.getStatus()) && !"CLOSED".equals(closure.getStatus())) {
            logger.error("Refusing to save day closure with invalid status: {}", closure.getStatus());
            return false;
        }

        boolean isUpdate = closure.getId() > 0;
        String sql;
        if (isUpdate) {
            sql = "UPDATE day_closure SET opening_balance = ?, system_cash = ?, system_upi = ?, system_card = ?, " +
                  "system_bank_transfer = ?, system_credit = ?, system_other = ?, " +
                  "system_total_expected = ?, actual_cash_counted = ?, cash_short_excess = ?, notes = ?, " +
                  "closed_by = ?, closed_at = ?, status = ?, " +
                  "sales_count = ?, sales_value = ?, returns_count = ?, returns_value = ?, " +
                  "total_cgst = ?, total_sgst = ?, total_igst = ?, outstanding_receivables = ?, " +
                  "outstanding_payables = ?, gross_profit = ?, terminal_id = ?, denomination_json = CAST(? AS jsonb), " +
                  "cash_withdrawn = ?, cash_in = ? " +
                  "WHERE id = ? AND tenant_id = ?";
        } else {
            sql = "INSERT INTO day_closure (closure_date, closed_by, opening_balance, " +
                  "system_cash, system_upi, system_card, system_bank_transfer, system_credit, system_other, system_total_expected, actual_cash_counted, " +
                  "cash_short_excess, notes, tenant_id, status, opened_at, " +
                  "sales_count, sales_value, returns_count, returns_value, " +
                  "total_cgst, total_sgst, total_igst, outstanding_receivables, " +
                  "outstanding_payables, gross_profit, terminal_id, denomination_json, cash_withdrawn, cash_in, closed_at) " +
                  "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?)";
        }

        Connection conn = null;
        try {
            conn = DatabaseUtil.getConnection();
            conn.setAutoCommit(false); // Begin atomic transaction

            // Serialize first-time closure creation for the same tenant/date/
            // terminal. The unique index remains the final guard, but this
            // transaction-scoped lock prevents concurrent callers from both
            // passing a pre-insert check on databases where the index is still
            // being upgraded.
            if (!isUpdate) {
                Integer terminalId = closure.getTerminalId();
                String lockKey = TenantContext.getCurrentTenantId() + "|"
                        + closure.getClosureDate() + "|"
                        + (terminalId == null ? "MAIN" : terminalId);
                // Acquire transaction-scoped advisory lock — this serializes all
                // concurrent INSERT attempts for the same tenant/date/terminal.
                // Once we hold the lock, no other transaction can sneak a duplicate
                // between our existence check and our own INSERT.
                try (PreparedStatement lockPs = conn.prepareStatement(
                        "SELECT pg_advisory_xact_lock(hashtext(?))")) {
                    lockPs.setString(1, lockKey);
                    try (ResultSet lockRs = lockPs.executeQuery()) {
                        // Consumed and closed cleanly to prevent resource leak
                    }
                }

                // Post-lock existence check: after holding the advisory lock we
                // ensure no active OPEN shift already exists for this tenant/terminal/date.
                // Multiple sequential shifts per day (e.g. morning shift closed, then evening shift
                // opened) are supported, but concurrent duplicate OPEN shifts are prevented.
                String existsSql = "SELECT 1 FROM day_closure WHERE tenant_id = ? "
                        + "AND closure_date = ? AND UPPER(status) = 'OPEN' AND "
                        + (terminalId == null ? "terminal_id IS NULL" : "terminal_id = ?")
                        + " LIMIT 1";
                try (PreparedStatement existsPs = conn.prepareStatement(existsSql)) {
                    existsPs.setInt(1, TenantContext.getCurrentTenantId());
                    existsPs.setDate(2, Date.valueOf(closure.getClosureDate()));
                    if (terminalId != null) existsPs.setInt(3, terminalId);
                    try (ResultSet existsRs = existsPs.executeQuery()) {
                        if (existsRs.next()) {
                            logger.warn("Duplicate active open day_closure blocked by advisory lock: tenant={} date={} terminal={}",
                                    TenantContext.getCurrentTenantId(), closure.getClosureDate(),
                                    terminalId == null ? "MAIN" : terminalId);
                            conn.rollback();
                            return false;
                        }
                    }
                }
            }

            try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                if (isUpdate) {
                    ps.setBigDecimal(1, closure.getOpeningBalance());
                    ps.setBigDecimal(2, closure.getSystemCash());
                    ps.setBigDecimal(3, closure.getSystemUpi());
                    ps.setBigDecimal(4, closure.getSystemCard());
                    ps.setBigDecimal(5, closure.getSystemBankTransfer());
                    ps.setBigDecimal(6, closure.getSystemCredit());
                    ps.setBigDecimal(7, closure.getSystemOther());
                    ps.setBigDecimal(8, closure.getSystemTotalExpected());
                    ps.setBigDecimal(9, closure.getActualCashCounted());
                    ps.setBigDecimal(10, closure.getCashShortExcess());
                    ps.setString(11, closure.getNotes());
                    boolean isClosing = "CLOSED".equalsIgnoreCase(closure.getStatus());
                    if (isClosing && userId > 0) {
                        ps.setInt(12, userId);
                    } else {
                        ps.setNull(12, Types.INTEGER);
                    }
                    if (isClosing) {
                        ps.setTimestamp(13, closure.getClosedAt() != null ? Timestamp.valueOf(closure.getClosedAt()) : Timestamp.valueOf(LocalDateTime.now()));
                    } else {
                        ps.setNull(13, Types.TIMESTAMP);
                    }
                    ps.setString(14, closure.getStatus());
                    ps.setInt(15, closure.getSalesCount());
                    ps.setBigDecimal(16, closure.getSalesValue());
                    ps.setInt(17, closure.getReturnsCount());
                    ps.setBigDecimal(18, closure.getReturnsValue());
                    ps.setBigDecimal(19, closure.getTotalCgst());
                    ps.setBigDecimal(20, closure.getTotalSgst());
                    ps.setBigDecimal(21, closure.getTotalIgst());
                    ps.setBigDecimal(22, closure.getOutstandingReceivables());
                    ps.setBigDecimal(23, closure.getOutstandingPayables());
                    ps.setBigDecimal(24, closure.getGrossProfit());
                    ps.setObject(25, closure.getTerminalId());
                    ps.setString(26, closure.getDenominationJson());
                    ps.setBigDecimal(27, closure.getCashWithdrawn());
                    ps.setBigDecimal(28, closure.getCashIn());
                    ps.setInt(29, closure.getId());
                    ps.setInt(30, TenantContext.getCurrentTenantId());
                } else {
                    ps.setDate(1, Date.valueOf(closure.getClosureDate()));
                    boolean isClosing = "CLOSED".equalsIgnoreCase(closure.getStatus());
                    if (isClosing && userId > 0) {
                        ps.setInt(2, userId);
                    } else {
                        ps.setNull(2, Types.INTEGER);
                    }
                    ps.setBigDecimal(3, closure.getOpeningBalance());
                    ps.setBigDecimal(4, closure.getSystemCash());
                    ps.setBigDecimal(5, closure.getSystemUpi());
                    ps.setBigDecimal(6, closure.getSystemCard());
                    ps.setBigDecimal(7, closure.getSystemBankTransfer());
                    ps.setBigDecimal(8, closure.getSystemCredit());
                    ps.setBigDecimal(9, closure.getSystemOther());
                    ps.setBigDecimal(10, closure.getSystemTotalExpected());
                    ps.setBigDecimal(11, closure.getActualCashCounted());
                    ps.setBigDecimal(12, closure.getCashShortExcess());
                    ps.setString(13, closure.getNotes());
                    ps.setInt(14, TenantContext.getCurrentTenantId());
                    ps.setString(15, closure.getStatus());
                    ps.setTimestamp(16, closure.getOpenedAt() != null ? Timestamp.valueOf(closure.getOpenedAt()) : Timestamp.valueOf(LocalDateTime.now()));
                    ps.setInt(17, closure.getSalesCount());
                    ps.setBigDecimal(18, closure.getSalesValue());
                    ps.setInt(19, closure.getReturnsCount());
                    ps.setBigDecimal(20, closure.getReturnsValue());
                    ps.setBigDecimal(21, closure.getTotalCgst());
                    ps.setBigDecimal(22, closure.getTotalSgst());
                    ps.setBigDecimal(23, closure.getTotalIgst());
                    ps.setBigDecimal(24, closure.getOutstandingReceivables());
                    ps.setBigDecimal(25, closure.getOutstandingPayables());
                    ps.setBigDecimal(26, closure.getGrossProfit());
                    ps.setObject(27, closure.getTerminalId());
                    ps.setString(28, closure.getDenominationJson());
                    ps.setBigDecimal(29, closure.getCashWithdrawn());
                    ps.setBigDecimal(30, closure.getCashIn());
                    if (isClosing) {
                        ps.setTimestamp(31, closure.getClosedAt() != null ? Timestamp.valueOf(closure.getClosedAt()) : Timestamp.valueOf(LocalDateTime.now()));
                    } else {
                        ps.setNull(31, Types.TIMESTAMP);
                    }
                }

                if (ps.executeUpdate() > 0) {
                    if (!isUpdate) {
                        try (ResultSet rs = ps.getGeneratedKeys()) {
                            if (rs.next()) closure.setId(rs.getInt(1));
                        }
                    }

                    // Link shift cash movements to this closure record (runs for both shift start and close)
                    new CashMovementDAO().linkMovementsToClosure(conn, closure.getId(), closure.getClosureDate());

                    // Phase 3: Capture Inventory Snapshot and Tax Digest (only on final closure)
                    // Closure evidence is core accounting data and must be
                    // archived regardless of whether owner-report delivery is
                    // enabled. The delivery setting only controls the outbox
                    // work that follows the committed closure.
                    if ("CLOSED".equals(closure.getStatus())) {
                        // ─────────────────────────────────────────────────────
                        // STRICT PRE-CLOSURE RECONCILIATION AUDITS (ANTI-DRIFT)
                        // ─────────────────────────────────────────────────────
                        int tenantId = TenantContext.getCurrentTenantId();
                        LocalDate cDate = closure.getClosureDate();
                        
                        // 1. Check for unresolved GL failures
                        String failuresCheckSql = "SELECT COUNT(*) FROM gl_posting_failure WHERE tenant_id = ? AND resolved = FALSE";
                        try (PreparedStatement checkPs = conn.prepareStatement(failuresCheckSql)) {
                            checkPs.setInt(1, tenantId);
                            try (ResultSet checkRs = checkPs.executeQuery()) {
                                if (checkRs.next() && checkRs.getInt(1) > 0) {
                                    throw new IllegalStateException("Day Closure Blocked: " + checkRs.getInt(1) + 
                                            " unresolved GL posting failures exist. Resolve failures before closing the day.");
                                }
                            }
                        }

                        // 2. Check for trial balance double-entry integrity
                        com.saitech.pos.service.GlReconciliationService reconService = new com.saitech.pos.service.GlReconciliationService();
                        if (!reconService.verifyTrialBalance(conn)) {
                            throw new IllegalStateException("Day Closure Blocked: Trial Balance is out of balance (Debits != Credits).");
                        }

                        // 3. Scan for operational vs GL mismatches for today
                        List<com.saitech.pos.service.GlReconciliationService.MismatchRecord> mismatches = 
                                reconService.scanOperationalMismatches(conn, cDate);
                        if (!mismatches.isEmpty()) {
                            throw new IllegalStateException("Day Closure Blocked: " + mismatches.size() + 
                                    " operational vs GL value mismatches detected for date " + cDate + 
                                    ". Example reference: " + mismatches.get(0).referenceNo());
                        }

                        // 4. Scan for orphaned operational transactions for today
                        List<com.saitech.pos.service.GlReconciliationService.OrphanRecord> orphans = 
                                reconService.scanOrphanedTransactions(conn, cDate);
                        if (!orphans.isEmpty()) {
                            throw new IllegalStateException("Day Closure Blocked: " + orphans.size() + 
                                    " orphaned operational transactions (completely missing GL posting logs) detected for date " + cDate + 
                                    ". Example reference: " + orphans.get(0).referenceNo());
                        }

                        snapshotStock(conn, closure.getId());
                        snapshotTaxDigest(conn, closure);

                        // Capture DR Checkpoint
                        int invItems = 0;
                        BigDecimal invValue = BigDecimal.ZERO;
                        String invSql = "SELECT COUNT(*) AS cnt, COALESCE(SUM((current_stock::numeric / COALESCE(NULLIF(pack_size, 0), NULLIF(ratio, 0), 1)) * COALESCE(mrp, 0)), 0) AS val " +
                                        "FROM item WHERE is_active = true AND tenant_id = ?";
                        try (PreparedStatement invPs = conn.prepareStatement(invSql)) {
                            invPs.setInt(1, TenantContext.getCurrentTenantId());
                            try (ResultSet invRs = invPs.executeQuery()) {
                                if (invRs.next()) {
                                    invItems = invRs.getInt("cnt");
                                    invValue = JdbcUtil.safeGetBigDecimal(invRs, "val");
                                }
                            }
                        }

                        BigDecimal totalTax = BigDecimal.ZERO;
                        if (closure.getTotalCgst() != null) totalTax = totalTax.add(closure.getTotalCgst());
                        if (closure.getTotalSgst() != null) totalTax = totalTax.add(closure.getTotalSgst());
                        if (closure.getTotalIgst() != null) totalTax = totalTax.add(closure.getTotalIgst());

                        DrCheckpointService.ClosureFinancials fin = new DrCheckpointService.ClosureFinancials(
                                closure.getSalesCount(),
                                closure.getSalesValue(),
                                closure.getReturnsCount(),
                                closure.getReturnsValue(),
                                totalTax,
                                closure.getGrossProfit(),
                                invValue,
                                invItems
                        );
                        DrCheckpointService.writeDayClosureCheckpoint(conn, closure.getId(), closure.getClosureDate(), fin);

                        // Link shift cash movements to this closure record
                        new CashMovementDAO().linkMovementsToClosure(conn, closure.getId(), closure.getClosureDate());
                    }

                    // Audit write inside the SAME transaction
                    String closureAuditDesc = String.format("Shift %s for %s | Expected: Rs. %s | Counted: Rs. %s | Diff: Rs. %s | Withdrawn: Rs. %s | In: Rs. %s",
                        closure.getStatus(), closure.getClosureDate(),
                        closure.getSystemTotalExpected() != null ? closure.getSystemTotalExpected() : BigDecimal.ZERO,
                        closure.getActualCashCounted() != null ? closure.getActualCashCounted() : BigDecimal.ZERO,
                        closure.getCashShortExcess() != null ? closure.getCashShortExcess() : BigDecimal.ZERO,
                        closure.getCashWithdrawn() != null ? closure.getCashWithdrawn() : BigDecimal.ZERO,
                        closure.getCashIn() != null ? closure.getCashIn() : BigDecimal.ZERO);
                    new AuditDAO().log(conn, "day_closure", closure.getId(),
                        isUpdate ? "UPDATE" : "INSERT",
                        closureAuditDesc,
                        closure.getClosedBy(), closure.getClosedByName());

                    // Transactional outbox: a final owner report can never be
                    // lost between closure commit and background processing.
                    if ("CLOSED".equals(closure.getStatus())) {
                        CompanySettings settings = new CompanySettingsDAO().loadSettings();
                        LocalDateTime reportEnd = LocalDateTime.now();
                        for (String recipient : OwnerReportSettings.recipients(settings.getEmail())) {
                            new OwnerReportDAO().enqueue(conn, closure.getClosureDate(),
                                    closure.getOpenedAt() != null ? closure.getOpenedAt() : closure.getClosureDate().atStartOfDay(),
                                    reportEnd, closure.getId(), "CLOSURE", recipient, false);
                        }
                    }
                    
                    conn.commit(); // Atomic commit
                    return true;
                }
            }
            conn.rollback();
        } catch (SQLException e) {
            logger.error("Error saving day closure — rolling back transaction", e);
            if (conn != null) {
                try { conn.rollback(); } catch (SQLException rb) {
                    logger.error("Rollback failed after closure save error", rb);
                }
            }
        } catch (RuntimeException e) {
            // Database triggers and JSON/accounting validations can surface as
            // unchecked exceptions. Roll back explicitly and let the controller
            // report the real cause instead of leaving the button apparently dead.
            logger.error("Unexpected error saving day closure — rolling back transaction", e);
            if (conn != null) {
                try { conn.rollback(); } catch (SQLException rb) {
                    logger.error("Rollback failed after unexpected closure save error", rb);
                }
            }
        } finally {
            if (conn != null) {
                try {
                    conn.setAutoCommit(true);
                    conn.close();
                } catch (SQLException e) {
                    logger.warn("Failed to restore connection state", e);
                }
            }
        }
        return false;
    }

    private void snapshotStock(Connection conn, int closureId) throws SQLException {
        // valuation and total_cost_value = (quantity / effective_pack_size) * purchase_rate
        // This ensures strip-based items (e.g. 14 tablets of a 7-tab strip) are valued at
        // pack count (2 strips) × rate, not raw tablet count × rate.
        String sql = "INSERT INTO day_closure_stock_snapshot (closure_id, item_id, batch_id, quantity, reserved_quantity, sellable_quantity, valuation, tenant_id, purchase_rate, total_cost_value) " +
                     "SELECT ?, ib.item_id, ib.id, ib.quantity, " +
                     "COALESCE(res.reserved_qty, 0), " +
                     "(ib.quantity - COALESCE(res.reserved_qty, 0)) as sellable_quantity, " +
                     "(ib.quantity::numeric / " + ExtendedReportDAO.EFFECTIVE_PACK_SIZE_SQL + ") * COALESCE(ib.purchase_rate, 0), " +
                     "ib.tenant_id, ib.purchase_rate, " +
                     "(ib.quantity::numeric / " + ExtendedReportDAO.EFFECTIVE_PACK_SIZE_SQL + ") * COALESCE(ib.purchase_rate, 0) " +
                     "FROM item_batch ib " +
                     "JOIN item i ON ib.item_id = i.id AND ib.tenant_id = i.tenant_id " +
                     "LEFT JOIN (" +
                     "    SELECT aoi.item_id, SUM(GREATEST(COALESCE(aoi.reserved_quantity, 0), COALESCE(aoi.procured_quantity, 0))) as reserved_qty " +
                     "    FROM advance_order_item aoi " +
                     "    JOIN advance_order ao ON ao.id = aoi.advance_order_id " +
                     "    WHERE ao.status NOT IN ('CANCELLED','EXPIRED','CONVERTED') AND ao.tenant_id = ? " +
                     "    GROUP BY aoi.item_id" +
                     ") res ON ib.item_id = res.item_id " +
                     "WHERE ib.quantity > 0 AND ib.tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, closureId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            ps.executeUpdate();
            logger.info("Inventory snapshot (including reservations) created for closure_id={}", closureId);
        }
    }

    private void snapshotTaxDigest(Connection conn, DayClosure closure) throws SQLException {
        // P1-4 Fix: query actual net taxable_value from line items instead of
        // approximating as (net_sales - net_returns - net_taxes), which drifts
        // when round_off or discount adjustments are present.
        String taxableSql = "SELECT " +
            "  COALESCE(SUM(s_tax), 0) - COALESCE(SUM(r_tax), 0) AS net_taxable " +
            "FROM (" +
            "  SELECT SUM(si.taxable_value) AS s_tax, 0 AS r_tax " +
            "  FROM sales_item si " +
            "  JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
            "  WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
            "    AND sinv.tenant_id = ? AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
            "  UNION ALL " +
            "  SELECT 0 AS s_tax, SUM(sri.taxable_value) AS r_tax " +
            "  FROM sales_return_item sri " +
            "  JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
            "  WHERE sr.return_date >= ? AND sr.return_date <= ? AND sr.tenant_id = ? " +
            ") t";

        BigDecimal netTaxable = BigDecimal.ZERO;
        LocalDateTime openedAt = closure.getOpenedAt() != null ? closure.getOpenedAt() : closure.getClosureDate().atStartOfDay();
        java.sql.Timestamp startTs = java.sql.Timestamp.valueOf(openedAt);
        java.sql.Timestamp endTs   = java.sql.Timestamp.valueOf(java.time.LocalDateTime.now());
        int tenantId = TenantContext.getCurrentTenantId();

        try (PreparedStatement ps = conn.prepareStatement(taxableSql)) {
            ps.setTimestamp(1, startTs);
            ps.setTimestamp(2, endTs);
            ps.setInt(3, tenantId);
            ps.setTimestamp(4, startTs);
            ps.setTimestamp(5, endTs);
            ps.setInt(6, tenantId);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                if (rs.next()) netTaxable = JdbcUtil.safeGetBigDecimal(rs, "net_taxable");
            }
        }

        String insertSql = "INSERT INTO day_closure_tax_digest " +
                           "(closure_id, total_taxable, total_cgst, total_sgst, total_igst, invoice_count, tenant_id) " +
                           "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
            ps.setInt(1, closure.getId());
            ps.setBigDecimal(2, netTaxable);
            ps.setBigDecimal(3, closure.getTotalCgst());
            ps.setBigDecimal(4, closure.getTotalSgst());
            ps.setBigDecimal(5, closure.getTotalIgst());
            ps.setInt(6, closure.getSalesCount() - closure.getReturnsCount());
            ps.setInt(7, tenantId);
            ps.executeUpdate();
            logger.info("Tax digest archived for closure_id={} with net_taxable={}", closure.getId(), netTaxable);
        }
    }
}
