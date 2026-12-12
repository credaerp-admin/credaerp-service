package com.saitech.pos.dao;

import com.saitech.pos.model.User;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.LinkedHashMap;

public class YearEndDAO {
    private static final Logger logger = LoggerFactory.getLogger(YearEndDAO.class);

    public record PreFlightResult(
            int unclosedShifts, int heldSales, int activeAdvanceOrders,
            int unfiledGstMonths, int negativeStockItems, int expiredStockItems, boolean alreadyClosed) {
        public boolean hasBlockingIssues() {
            return unclosedShifts > 0 || heldSales > 0 || negativeStockItems > 0 || alreadyClosed;
        }
        public boolean hasWarnings() {
            return activeAdvanceOrders > 0 || unfiledGstMonths > 0 || expiredStockItems > 0;
        }
    }
    private final ConnectionProvider connectionProvider;
    private final IntSupplier tenantIdSupplier;
    private final Supplier<User> currentUserSupplier;
    private final Supplier<LocalDateTime> nowSupplier;

    public YearEndDAO() {
        this(DatabaseUtil::getConnection, TenantContext::getCurrentTenantId, SessionManager::getCurrentUser, LocalDateTime::now);
    }

    YearEndDAO(ConnectionProvider connectionProvider,
               IntSupplier tenantIdSupplier,
               Supplier<User> currentUserSupplier,
               Supplier<LocalDateTime> nowSupplier) {
        this.connectionProvider = connectionProvider;
        this.tenantIdSupplier = tenantIdSupplier;
        this.currentUserSupplier = currentUserSupplier;
        this.nowSupplier = nowSupplier;
    }

    public PreFlightResult preFlightCheck(LocalDate fyStart, LocalDate fyEnd) {
        int tenantId = tenantIdSupplier.getAsInt();
        try (Connection conn = connectionProvider.getConnection()) {
            int unclosed = queryInt(conn,
                "SELECT COUNT(*) FROM day_closure WHERE tenant_id=? AND closure_date>=? AND closure_date<=? AND status!='CLOSED'",
                tenantId, java.sql.Date.valueOf(fyStart), java.sql.Date.valueOf(fyEnd));
            int held = queryInt(conn,
                "SELECT COUNT(*) FROM sales_invoice WHERE tenant_id=? AND status='HOLD'",
                tenantId);
            int advOrders = queryInt(conn,
                "SELECT COUNT(*) FROM advance_order WHERE tenant_id=? AND status NOT IN ('CANCELLED','EXPIRED','CONVERTED')",
                tenantId);
            String fyLabel = buildFinancialYearLabel(fyEnd);
            String cleanFy = fyLabel.replace("FY ", "").trim();
            int unfiledGst = queryInt(conn,
                "SELECT COUNT(*) FROM gst_filing_period WHERE tenant_id=? AND (financial_year=? OR financial_year=?) AND gstr1_status='OPEN'",
                tenantId, fyLabel, cleanFy);
            int negStock = queryInt(conn,
                "SELECT COUNT(*) FROM item_batch WHERE tenant_id=? AND quantity<0",
                tenantId);
            int expiredStock = queryInt(conn,
                "SELECT COUNT(*) FROM item_batch WHERE tenant_id=? AND quantity>0 AND expiry_date IS NOT NULL AND expiry_date < CURRENT_DATE",
                tenantId);
            boolean closed = queryInt(conn,
                "SELECT COUNT(*) FROM financial_year_closure WHERE tenant_id=? AND fy_end_date=? AND status='CLOSED'",
                tenantId, java.sql.Date.valueOf(fyEnd)) > 0;
            return new PreFlightResult(unclosed, held, advOrders, unfiledGst, negStock, expiredStock, closed);
        } catch (SQLException e) {
            logger.error("Pre-flight check failed", e);
            throw new IllegalStateException("Could not run pre-flight checks.", e);
        }
    }

    public boolean isYearClosed(LocalDate date) {
        try (Connection conn = connectionProvider.getConnection()) {
            return isYearClosed(conn, date);
        } catch (SQLException e) {
            logger.warn("isYearClosed check failed for {}", date, e);
            return false;
        }
    }

    public boolean isYearClosed(Connection conn, LocalDate date) throws SQLException {
        int tenantId = tenantIdSupplier.getAsInt();
        return queryInt(conn,
            "SELECT COUNT(*) FROM financial_year_closure WHERE tenant_id=? AND fy_start_date<=? AND fy_end_date>=? AND status='CLOSED'",
            tenantId, java.sql.Date.valueOf(date), java.sql.Date.valueOf(date)) > 0;
    }

    private int queryInt(Connection conn, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public YearEndResult closeFinancialYear(LocalDate fyStart, LocalDate fyEnd) {
        try (Connection conn = connectionProvider.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            try {
                conn.setAutoCommit(false);

                int tenantId = tenantIdSupplier.getAsInt();
                String financialYearLabel = buildFinancialYearLabel(fyEnd);
                
                // Clean up any previous REOPENED closure for this period before creating a fresh closure
                String sqlCleanReopened = "DELETE FROM financial_year_closure WHERE tenant_id = ? AND fy_end_date = ? AND status = 'REOPENED'";
                try (PreparedStatement ps = conn.prepareStatement(sqlCleanReopened)) {
                    ps.setInt(1, tenantId);
                    ps.setDate(2, Date.valueOf(fyEnd));
                    int cleaned = ps.executeUpdate();
                    if (cleaned > 0) {
                        logger.info("Cleaned up {} previous REOPENED closure record(s) for FY end {}", cleaned, fyEnd);
                    }
                }

                // 1. Insert header
                int closureId = insertClosure(conn, fyStart, fyEnd, financialYearLabel, tenantId);

                // 2. Snapshots
                snapshotBatchInventory(conn, closureId, tenantId);
                snapshotBalances(conn, closureId, tenantId);
                snapshotGstDigest(conn, closureId, fyStart, fyEnd, tenantId);

                // 2b. ITC Reversal for expired/written-off stock (GAP 2)
                computeItcReversalForExpiredStock(conn, closureId, fyStart, fyEnd, tenantId);

                // 3. Accounting Carry-Forward
                carryForwardCustomerBalances(conn, tenantId);
                carryForwardVendorBalances(conn, tenantId);

                // 3b. ITC Carry-Forward at FY boundary (March closing → April opening)
                carryForwardItcAtYearEnd(conn, fyEnd, tenantId);

                // 3c. CA Phase 1: GL Year-End Closing Voucher (nominal account closure → retained earnings)
                User closureUser = currentUserSupplier.get();
                int closureUserId = closureUser != null ? closureUser.getId() : 0;
                postGlYearEndClosingVoucher(conn, closureId, fyStart, fyEnd, tenantId, closureUserId);

                // 3d. CA Phase 1: GL Opening Balance Voucher (balance sheet roll-forward into next FY)
                LocalDate nextFyStart = fyEnd.plusDays(1);
                postGlOpeningBalanceVoucher(conn, closureId, nextFyStart, tenantId, closureUserId);

                // 3e. CA Phase 1: Party Ledger B/F entries (customer + vendor)
                carryForwardPartyLedgers(conn, nextFyStart, tenantId, financialYearLabel);

                // 4. Transaction Locking
                lockTransactions(conn, fyStart, fyEnd, tenantId);
                lockGstPeriods(conn, financialYearLabel, tenantId);

                // 5. Counter Pre-seed (Phase 4)
                preSeedInvoiceCounters(conn, fyEnd.plusDays(1), tenantId);

                // Phase 5: Background Archival
                archiveHistoricalData(conn, fyEnd, tenantId);

                // 6. Finalize Summary
                YearEndResult result = loadClosureSummary(conn, closureId, financialYearLabel);
                updateClosureSummary(conn, result, closureId, tenantId);
                insertAuditLog(conn, closureId, result, fyEnd, tenantId);

                conn.commit();
                return result;
            } catch (SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackError) {
                    logger.warn("Rollback failed during year-end closure", rollbackError);
                }
                if ("23505".equals(e.getSQLState())) {
                    throw new IllegalStateException("Year-end has already been closed for this period.", e);
                }
                logger.error("Error closing financial year for {}", fyEnd, e);
                throw new IllegalStateException("Could not complete year-end closure.", e);
            } finally {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                } catch (SQLException autoCommitEx) {
                    logger.error("Failed to restore auto-commit", autoCommitEx);
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to obtain database connection for year-end closure", e);
            throw new IllegalStateException("Database connection failure.", e);
        }
    }

    private int insertClosure(Connection conn, LocalDate fyStart, LocalDate fyEnd, String financialYearLabel, int tenantId) throws SQLException {
        String sql = "INSERT INTO financial_year_closure " +
                "(closure_date, financial_year_label, fy_start_date, fy_end_date, item_count, total_quantity, total_cost_value, total_mrp_value, closed_by, tenant_id, status) " +
                "VALUES (CURRENT_DATE, ?, ?, ?, 0, 0, 0, 0, ?, ?, 'CLOSED') RETURNING id";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, financialYearLabel);
            ps.setDate(2, Date.valueOf(fyStart));
            ps.setDate(3, Date.valueOf(fyEnd));
            User currentUser = currentUserSupplier.get();
            if (currentUser != null) {
                ps.setInt(4, currentUser.getId());
            } else {
                ps.setNull(4, java.sql.Types.INTEGER);
            }
            ps.setInt(5, tenantId);

            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Failed to create closure header.");
                return rs.getInt(1);
            }
        }
    }

    private void snapshotBatchInventory(Connection conn, int closureId, int tenantId) throws SQLException {
        // Snapshot to batch table (enterprise)
        // cost_value = (quantity / effective_pack_size) * purchase_rate
        // pack_size precedence: i.pack_size > i.ratio > parsed net_content > 1
        String sqlBatch = "INSERT INTO financial_year_closure_batch " +
                "(closure_id, item_id, batch_id, batch_no, expiry_date, quantity, purchase_rate, mrp, cost_value, vendor_id, tenant_id) " +
                "SELECT ?, ib.item_id, ib.id, ib.batch_no, ib.expiry_date, ib.quantity, ib.purchase_rate, ib.mrp, " +
                "ROUND((ib.quantity::numeric / " + ExtendedReportDAO.EFFECTIVE_PACK_SIZE_SQL + ") * COALESCE(ib.purchase_rate, 0), 2), ib.vendor_id, ib.tenant_id " +
                "FROM item_batch ib " +
                "JOIN item i ON ib.item_id = i.id AND ib.tenant_id = i.tenant_id " +
                "WHERE ib.tenant_id = ? AND ib.quantity > 0";
        try (PreparedStatement ps = conn.prepareStatement(sqlBatch)) {
            ps.setInt(1, closureId);
            ps.setInt(2, tenantId);
            ps.executeUpdate();
        }

        // Maintain backward compatibility with item table snapshot
        // cost_value and mrp_value both pack-size normalised
        String sqlItem = "INSERT INTO financial_year_closure_item " +
                "(closure_id, item_id, item_name, barcode, quantity, purchase_rate, selling_rate, mrp, cost_value, mrp_value, tenant_id) " +
                "SELECT ?, i.id, i.name, i.barcode, SUM(ib.quantity), AVG(ib.purchase_rate), i.selling_rate, i.mrp, " +
                "SUM(ROUND((ib.quantity::numeric / " + ExtendedReportDAO.EFFECTIVE_PACK_SIZE_SQL + ") * COALESCE(ib.purchase_rate, 0), 2)), " +
                "SUM(ROUND((ib.quantity::numeric / " + ExtendedReportDAO.EFFECTIVE_PACK_SIZE_SQL + ") * COALESCE(NULLIF(i.mrp, 0), NULLIF(i.selling_rate, 0), 0), 2)), ? " +
                "FROM item i JOIN item_batch ib ON i.id = ib.item_id AND ib.tenant_id = i.tenant_id " +
                "WHERE i.tenant_id = ? AND i.is_active = true AND ib.quantity > 0 " +
                "GROUP BY i.id, i.name, i.barcode, i.selling_rate, i.mrp";
        try (PreparedStatement ps = conn.prepareStatement(sqlItem)) {
            ps.setInt(1, closureId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            ps.executeUpdate();
        }
    }

    private YearEndResult loadClosureSummary(Connection conn, int closureId, String financialYearLabel) throws SQLException {
        String sql = "SELECT h.status, h.fy_end_date, COUNT(i.id) AS item_count, COALESCE(SUM(i.quantity), 0) AS total_quantity, " +
                "COALESCE(SUM(i.cost_value), 0) AS total_cost_value, COALESCE(SUM(i.mrp_value), 0) AS total_mrp_value, " +
                "COALESCE(u.full_name, u.username, '—') AS closed_by_name " +
                "FROM financial_year_closure h LEFT JOIN financial_year_closure_item i ON h.id = i.closure_id " +
                "LEFT JOIN app_user u ON u.id = h.closed_by " +
                "WHERE h.id = ? GROUP BY h.id, h.status, h.fy_end_date, u.full_name, u.username";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, closureId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new YearEndResult(closureId, financialYearLabel, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, "OPEN", LocalDate.now(), "—");
                }

                return new YearEndResult(
                        closureId,
                        financialYearLabel,
                        JdbcUtil.safeGetInt(rs, "item_count"),
                        JdbcUtil.safeGetInt(rs, "total_quantity"),
                        JdbcUtil.safeGetBigDecimal(rs, "total_cost_value"),
                        JdbcUtil.safeGetBigDecimal(rs, "total_mrp_value"),
                        rs.getString("status"),
                        rs.getDate("fy_end_date").toLocalDate(),
                        rs.getString("closed_by_name"));
            }
        }
    }

    private void updateClosureSummary(Connection conn, YearEndResult result, int closureId, int tenantId) throws SQLException {
        String sql = "UPDATE financial_year_closure SET item_count = ?, total_quantity = ?, total_cost_value = ?, total_mrp_value = ? " +
                "WHERE id = ? AND tenant_id = ?";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, result.itemCount());
            ps.setInt(2, result.totalQuantity());
            ps.setBigDecimal(3, result.totalCostValue());
            ps.setBigDecimal(4, result.totalMrpValue());
            ps.setInt(5, closureId);
            ps.setInt(6, tenantId);
            ps.executeUpdate();
        }
    }

    private void snapshotBalances(Connection conn, int closureId, int tenantId) throws SQLException {
        String sqlCust = "INSERT INTO financial_year_closure_balance (closure_id, entity_type, entity_id, entity_name, opening_balance, closing_balance, tenant_id) " +
                "SELECT ?, 'CUSTOMER', id, name, opening_balance, current_balance, tenant_id FROM customer WHERE tenant_id = ? AND is_active = true";
        try (PreparedStatement ps = conn.prepareStatement(sqlCust)) {
            ps.setInt(1, closureId);
            ps.setInt(2, tenantId);
            ps.executeUpdate();
        }

        String sqlVend = "INSERT INTO financial_year_closure_balance (closure_id, entity_type, entity_id, entity_name, opening_balance, closing_balance, tenant_id) " +
                "SELECT ?, 'VENDOR', id, name, opening_balance, outstanding_balance, tenant_id FROM vendor WHERE tenant_id = ? AND is_active = true";
        try (PreparedStatement ps = conn.prepareStatement(sqlVend)) {
            ps.setInt(1, closureId);
            ps.setInt(2, tenantId);
            ps.executeUpdate();
        }
    }

    private void snapshotGstDigest(Connection conn, int closureId, LocalDate start, LocalDate end, int tenantId) throws SQLException {
        // Phase 1: Insert with sales data
        String sqlSales = "INSERT INTO financial_year_closure_gst " +
                "(closure_id, total_sales_taxable, total_sales_cgst, total_sales_sgst, total_sales_igst, total_sales_net, invoice_count, tenant_id) " +
                "SELECT ?, COALESCE(SUM(taxable_amount),0), COALESCE(SUM(cgst_amount),0), COALESCE(SUM(sgst_amount),0), " +
                "COALESCE(SUM(igst_amount),0), COALESCE(SUM(total_amount),0), COUNT(*), ? " +
                "FROM sales_invoice WHERE tenant_id = ? AND invoice_date >= ? AND invoice_date <= ? AND (status IS NULL OR status != 'CANCELLED')";
        try (PreparedStatement ps = conn.prepareStatement(sqlSales)) {
            ps.setInt(1, closureId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            ps.setDate(4, Date.valueOf(start));
            ps.setDate(5, Date.valueOf(end));
            ps.executeUpdate();
        }

        // Phase 2: Update with purchase data
        String sqlPurchase = "UPDATE financial_year_closure_gst SET " +
                "total_purchase_taxable = sub.ptax, total_purchase_cgst = sub.pcgst, " +
                "total_purchase_sgst = sub.psgst, total_purchase_igst = sub.pigst, total_purchase_net = sub.pnet " +
                "FROM (SELECT COALESCE(SUM(total_amount),0) AS ptax, COALESCE(SUM(cgst_amount),0) AS pcgst, " +
                "COALESCE(SUM(sgst_amount),0) AS psgst, COALESCE(SUM(igst_amount),0) AS pigst, " +
                "COALESCE(SUM(net_amount),0) AS pnet " +
                "FROM purchase_invoice WHERE tenant_id = ? AND invoice_date >= ? AND invoice_date <= ?) sub " +
                "WHERE closure_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sqlPurchase)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end));
            ps.setInt(4, closureId);
            ps.executeUpdate();
        }

        // Phase 3: Update with sales returns total
        String sqlSalesReturns = "UPDATE financial_year_closure_gst SET total_sales_returns = sub.sr_net, " +
                "return_count = sub.sr_count " +
                "FROM (SELECT COALESCE(SUM(net_amount),0) AS sr_net, COUNT(*) AS sr_count " +
                "FROM sales_return WHERE tenant_id = ? AND return_date >= ? AND return_date <= ?) sub " +
                "WHERE closure_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sqlSalesReturns)) {
            ps.setInt(1, tenantId);
            ps.setTimestamp(2, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(3, Timestamp.valueOf(end.atTime(23, 59, 59)));
            ps.setInt(4, closureId);
            ps.executeUpdate();
        }

        // Phase 4: Update with purchase returns total
        String sqlPurchaseReturns = "UPDATE financial_year_closure_gst SET total_purchase_returns = sub.pr_net " +
                "FROM (SELECT COALESCE(SUM(net_amount),0) AS pr_net " +
                "FROM purchase_return WHERE tenant_id = ? AND return_date >= ? AND return_date <= ?) sub " +
                "WHERE closure_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sqlPurchaseReturns)) {
            ps.setInt(1, tenantId);
            ps.setTimestamp(2, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(3, Timestamp.valueOf(end.atTime(23, 59, 59)));
            ps.setInt(4, closureId);
            ps.executeUpdate();
        }

        // Phase 5: Compute annual turnover and ITC figures
        String sqlFinalize = "UPDATE financial_year_closure_gst SET " +
                "annual_turnover = COALESCE(total_sales_net,0) - COALESCE(total_sales_returns,0), " +
                "itc_available = COALESCE(total_purchase_cgst,0) + COALESCE(total_purchase_sgst,0) + COALESCE(total_purchase_igst,0), " +
                "itc_claimed = COALESCE(total_purchase_cgst,0) + COALESCE(total_purchase_sgst,0) + COALESCE(total_purchase_igst,0) " +
                "WHERE closure_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sqlFinalize)) {
            ps.setInt(1, closureId);
            ps.executeUpdate();
        }
    }

    /**
     * GAP 2: Compute ITC reversal for expired stock batches and stock write-offs.
     * 
     * For pharmacy: expired stock that has qty > 0 still sitting in inventory means the GST
     * paid on purchase of those goods should be reversed (ITC reversal under Rule 43).
     * Similarly, stock written off via stock adjustments (negative differences) during the FY
     * represents goods no longer available for taxable supply.
     */
    private void computeItcReversalForExpiredStock(Connection conn, int closureId, LocalDate fyStart, LocalDate fyEnd, int tenantId) throws SQLException {
        BigDecimal expiredStockItcReversal = BigDecimal.ZERO;
        BigDecimal writeOffItcReversal = BigDecimal.ZERO;

        // 1. Expired batches: compute GST paid on expired stock still in inventory
        // GST component = (qty / effective_pack_size) * purchase_rate * tax_pct / 100
        // Use simple NULLIF(pack_size,0) fallback — sufficient for ITC reversal estimate
        String sqlExpired = "SELECT COALESCE(SUM(" +
                "(ib.quantity::numeric / NULLIF(COALESCE(i.pack_size, 1), 0))" +
                " * COALESCE(ib.purchase_rate, 0)" +
                " * COALESCE(t.percentage, 0) / 100), 0) " +
                "FROM item_batch ib " +
                "JOIN item i ON ib.item_id = i.id " +
                "LEFT JOIN tax t ON i.tax_id = t.id " +
                "WHERE ib.tenant_id = ? AND ib.quantity > 0 AND ib.expiry_date IS NOT NULL AND ib.expiry_date <= ?";
        try (PreparedStatement ps = conn.prepareStatement(sqlExpired)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(fyEnd));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getBigDecimal(1) != null) expiredStockItcReversal = rs.getBigDecimal(1);
            }
        }

        // Stock write-offs: sum of GST on negative stock adjustments during the FY
        String sqlWriteOff = "SELECT COALESCE(SUM(" +
                "(ABS(sal.difference)::numeric / NULLIF(COALESCE(i.pack_size, 1), 0))" +
                " * COALESCE(ib.purchase_rate, 0)" +
                " * COALESCE(t.percentage, 0) / 100), 0) " +
                "FROM stock_adjustment_log sal " +
                "JOIN item_batch ib ON sal.batch_id = ib.id " +
                "JOIN item i ON sal.item_id = i.id " +
                "LEFT JOIN tax t ON i.tax_id = t.id " +
                "WHERE sal.tenant_id = ? AND sal.difference < 0 " +
                "AND sal.adjustment_date >= ? AND sal.adjustment_date <= ?";
        try (PreparedStatement ps = conn.prepareStatement(sqlWriteOff)) {
            ps.setInt(1, tenantId);
            ps.setTimestamp(2, Timestamp.valueOf(fyStart.atStartOfDay()));
            ps.setTimestamp(3, Timestamp.valueOf(fyEnd.atTime(23, 59, 59)));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getBigDecimal(1) != null) writeOffItcReversal = rs.getBigDecimal(1);
            }
        }

        BigDecimal totalReversal = expiredStockItcReversal.add(writeOffItcReversal);

        if (totalReversal.compareTo(BigDecimal.ZERO) > 0) {
            // Update the GST digest: reduce itc_claimed by the reversal amount
            String sqlUpdate = "UPDATE financial_year_closure_gst SET " +
                    "itc_claimed = GREATEST(COALESCE(itc_claimed, 0) - ?, 0) " +
                    "WHERE closure_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sqlUpdate)) {
                ps.setBigDecimal(1, totalReversal);
                ps.setInt(2, closureId);
                ps.executeUpdate();
            }

            logger.info("ITC Reversal computed for closure {}: expired_stock={}, write_offs={}, total_reversal={}",
                    closureId, expiredStockItcReversal, writeOffItcReversal, totalReversal);
        }
    }

    private void carryForwardCustomerBalances(Connection conn, int tenantId) throws SQLException {
        String sql = "UPDATE customer SET opening_balance = current_balance WHERE tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.executeUpdate();
        }
    }

    private void carryForwardVendorBalances(Connection conn, int tenantId) throws SQLException {
        String sql = "UPDATE vendor SET opening_balance = outstanding_balance WHERE tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.executeUpdate();
        }
    }

    /**
     * GAP 7 Fix: Carry forward the closing ITC balance from March (last month of FY)
     * to April (first month of next FY) during year-end closure.
     */
    private void carryForwardItcAtYearEnd(Connection conn, LocalDate fyEnd, int tenantId) throws SQLException {
        // March of the closing FY (support both portal "032026" and ISO "2026-03")
        String marchPeriod = String.format("%02d%04d", fyEnd.getMonthValue(), fyEnd.getYear());
        String marchIso = YearMonth.from(fyEnd).toString();
        // April of the next FY (e.g., "042026")
        LocalDate nextFyStart = fyEnd.plusDays(1);
        String aprilPeriod = String.format("%02d%04d", nextFyStart.getMonthValue(), nextFyStart.getYear());
        int nextStartYear = nextFyStart.getMonthValue() >= 4 ? nextFyStart.getYear() : nextFyStart.getYear() - 1;
        String nextFyYear = String.format("%d-%d", nextStartYear, nextStartYear + 1);

        // Read closing ITC balance from March
        BigDecimal closingItc = BigDecimal.ZERO;
        String sqlRead = "SELECT closing_itc_balance FROM gst_filing_period WHERE tenant_id = ? AND (tax_period = ? OR tax_period = ?)";
        try (PreparedStatement ps = conn.prepareStatement(sqlRead)) {
            ps.setInt(1, tenantId);
            ps.setString(2, marchPeriod);
            ps.setString(3, marchIso);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getBigDecimal(1) != null) {
                    closingItc = rs.getBigDecimal(1);
                }
            }
        }

        // If no explicit closing balance, compute from total purchase GST minus purchase return GST
        if (closingItc.compareTo(BigDecimal.ZERO) == 0) {
            String sqlComputeItc = "SELECT COALESCE(SUM(cgst_amount + sgst_amount + igst_amount), 0) " +
                    "FROM purchase_invoice WHERE tenant_id = ? AND itc_eligible = true " +
                    "AND invoice_date >= ? AND invoice_date <= ?";
            LocalDate fyStart = LocalDate.of(fyEnd.getYear() - (fyEnd.getMonthValue() >= 4 ? 0 : 1), 4, 1);
            try (PreparedStatement ps = conn.prepareStatement(sqlComputeItc)) {
                ps.setInt(1, tenantId);
                ps.setDate(2, Date.valueOf(fyStart));
                ps.setDate(3, Date.valueOf(fyEnd));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) closingItc = rs.getBigDecimal(1);
                }
            }
        }

        // Upsert April opening ITC balance
        String sqlUpsert = "INSERT INTO gst_filing_period (tenant_id, financial_year, tax_period, opening_itc_balance, updated_at) " +
                "VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP) " +
                "ON CONFLICT (tenant_id, tax_period) DO UPDATE SET opening_itc_balance = EXCLUDED.opening_itc_balance, updated_at = CURRENT_TIMESTAMP";
        try (PreparedStatement ps = conn.prepareStatement(sqlUpsert)) {
            ps.setInt(1, tenantId);
            ps.setString(2, nextFyYear);
            ps.setString(3, aprilPeriod);
            ps.setBigDecimal(4, closingItc);
            ps.executeUpdate();
        }

        logger.info("ITC carry-forward: March {} closing={} → April {} opening={}", marchPeriod, closingItc, aprilPeriod, closingItc);
    }

    // =============================== CA Phase 1 – GL Double-Entry Closure ================================

    /**
     * Posts a balanced GL closing journal voucher on the last day of the financial year.
     *
     * <p>For every INCOME account with a net credit balance: Debit the account (zero it out), credit RETAINED_EARNINGS.
     * For every EXPENSE account with a net debit balance: Credit the account (zero it out), debit RETAINED_EARNINGS.
     * Net effect: all nominal accounts are closed to zero; retained earnings reflects exact net profit/loss.
     */
    private void postGlYearEndClosingVoucher(Connection conn, int closureId, LocalDate fyStart,
                                              LocalDate fyEnd, int tenantId, int createdBy) throws SQLException {
        GlAccountDAO accountDAO = new GlAccountDAO();
        accountDAO.ensureTenantAccounts(conn, tenantId);
        Map<String, Integer> codeToId = accountDAO.loadCodeToId(conn, tenantId);

        Integer retainedId = codeToId.get("RETAINED_EARNINGS");
        if (retainedId == null) {
            logger.warn("RETAINED_EARNINGS account not found for tenant {}; skipping GL closing voucher", tenantId);
            return;
        }

        // Query net balance per nominal (INCOME / EXPENSE) account in the closed FY
        String sql = "SELECT a.id, a.code, a.name, a.account_type, " +
                "COALESCE(SUM(l.debit),0) AS total_debit, COALESCE(SUM(l.credit),0) AS total_credit " +
                "FROM gl_account a " +
                "JOIN gl_voucher_line l ON l.account_id = a.id AND l.tenant_id = a.tenant_id " +
                "JOIN gl_voucher v ON v.id = l.voucher_id AND v.tenant_id = a.tenant_id " +
                "WHERE a.tenant_id = ? AND a.account_type IN ('INCOME','EXPENSE') " +
                "  AND v.status = 'POSTED' AND v.voucher_date >= ? AND v.voucher_date <= ? " +
                "  AND v.voucher_type NOT IN ('YEAR_END_CLOSING','OPENING_BALANCE') " +
                "GROUP BY a.id, a.code, a.name, a.account_type " +
                "HAVING COALESCE(SUM(l.debit),0) <> 0 OR COALESCE(SUM(l.credit),0) <> 0";

        List<GlVoucherDAO.GlLine> lines = new ArrayList<>();
        BigDecimal retainedDr = BigDecimal.ZERO;
        BigDecimal retainedCr = BigDecimal.ZERO;

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(fyStart));
            ps.setDate(3, Date.valueOf(fyEnd));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int accountId = rs.getInt("id");
                    String accType = rs.getString("account_type");
                    BigDecimal dr = rs.getBigDecimal("total_debit");
                    BigDecimal cr = rs.getBigDecimal("total_credit");

                    if ("INCOME".equals(accType)) {
                        // Net credit balance (income) → debit account, credit RETAINED_EARNINGS
                        BigDecimal netCredit = cr.subtract(dr);
                        if (netCredit.compareTo(BigDecimal.ZERO) > 0) {
                            lines.add(new GlVoucherDAO.GlLine(accountId, netCredit, BigDecimal.ZERO,
                                    "Year-end closing - " + rs.getString("name")));
                            retainedCr = retainedCr.add(netCredit);
                        } else if (netCredit.compareTo(BigDecimal.ZERO) < 0) {
                            // Income account has net debit (abnormal) — credit RETAINED_EARNINGS as negative (i.e. debit)
                            BigDecimal abs = netCredit.abs();
                            lines.add(new GlVoucherDAO.GlLine(accountId, BigDecimal.ZERO, abs,
                                    "Year-end closing (net-debit income) - " + rs.getString("name")));
                            retainedDr = retainedDr.add(abs);
                        }
                    } else { // EXPENSE
                        BigDecimal netDebit = dr.subtract(cr);
                        if (netDebit.compareTo(BigDecimal.ZERO) > 0) {
                            lines.add(new GlVoucherDAO.GlLine(accountId, BigDecimal.ZERO, netDebit,
                                    "Year-end closing - " + rs.getString("name")));
                            retainedDr = retainedDr.add(netDebit);
                        } else if (netDebit.compareTo(BigDecimal.ZERO) < 0) {
                            BigDecimal abs = netDebit.abs();
                            lines.add(new GlVoucherDAO.GlLine(accountId, abs, BigDecimal.ZERO,
                                    "Year-end closing (net-credit expense) - " + rs.getString("name")));
                            retainedCr = retainedCr.add(abs);
                        }
                    }
                }
            }
        }

        if (lines.isEmpty()) {
            logger.info("No nominal account activity for tenant {} FY {} → {}; GL closing voucher skipped", tenantId, fyStart, fyEnd);
            return;
        }

        // Net: if retainedCr > retainedDr → net profit → credit RETAINED_EARNINGS with the difference
        BigDecimal retainedNet = retainedCr.subtract(retainedDr);
        if (retainedNet.compareTo(BigDecimal.ZERO) > 0) {
            // Net profit: credit RETAINED_EARNINGS
            lines.add(new GlVoucherDAO.GlLine(retainedId, BigDecimal.ZERO, retainedNet,
                    "Year-end P&L transfer — Net Profit"));
        } else if (retainedNet.compareTo(BigDecimal.ZERO) < 0) {
            // Net loss: debit RETAINED_EARNINGS
            lines.add(new GlVoucherDAO.GlLine(retainedId, retainedNet.abs(), BigDecimal.ZERO,
                    "Year-end P&L transfer — Net Loss"));
        } else {
            // Exactly balanced: no retained earnings entry needed (break-even)
            logger.info("Tenant {} FY is break-even; no RETAINED_EARNINGS entry posted", tenantId);
        }

        GlVoucherDAO glDAO = new GlVoucherDAO();
        Integer voucherId = glDAO.insertVoucherIfAbsent(conn, tenantId, fyEnd,
                "YEAR_END_CLOSING",
                "Statutory year-end closing journal — all nominal accounts closed to Retained Earnings",
                "YEAR_END_CLOSING", closureId, "YEC-" + closureId, createdBy, lines);
        logger.info("GL Year-End Closing Voucher posted: voucherId={} for closureId={} tenantId={} netP&L={}",
                voucherId, closureId, tenantId, retainedNet.setScale(2, RoundingMode.HALF_UP));
    }

    /**
     * Posts a balanced GL opening balance voucher on the first day of the next financial year.
     *
     * <p>All ASSET, LIABILITY, and EQUITY accounts with non-zero closing balances get a mirrored
     * opening entry so the new FY starts with a correct, balanced trial balance.
     */
    private void postGlOpeningBalanceVoucher(Connection conn, int closureId, LocalDate nextFyStart,
                                              int tenantId, int createdBy) throws SQLException {
        LocalDate fyEnd = nextFyStart.minusDays(1);

        GlAccountDAO accountDAO = new GlAccountDAO();
        accountDAO.ensureTenantAccounts(conn, tenantId);

        // Cumulative trial balance: net debit/credit per balance sheet account up to fyEnd
        String sql = "SELECT a.id, a.code, a.name, a.account_type, " +
                "COALESCE(SUM(l.debit),0) AS total_debit, COALESCE(SUM(l.credit),0) AS total_credit " +
                "FROM gl_account a " +
                "JOIN gl_voucher_line l ON l.account_id = a.id AND l.tenant_id = a.tenant_id " +
                "JOIN gl_voucher v ON v.id = l.voucher_id AND v.tenant_id = a.tenant_id " +
                "WHERE a.tenant_id = ? AND a.account_type IN ('ASSET','LIABILITY','EQUITY') " +
                "  AND v.status = 'POSTED' AND v.voucher_date <= ? " +
                "GROUP BY a.id, a.code, a.name, a.account_type " +
                "HAVING COALESCE(SUM(l.debit),0) <> COALESCE(SUM(l.credit),0)";

        List<GlVoucherDAO.GlLine> lines = new ArrayList<>();
        BigDecimal totalDr = BigDecimal.ZERO;
        BigDecimal totalCr = BigDecimal.ZERO;

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(fyEnd));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int accountId = rs.getInt("id");
                    String accType = rs.getString("account_type");
                    BigDecimal dr = rs.getBigDecimal("total_debit");
                    BigDecimal cr = rs.getBigDecimal("total_credit");
                    BigDecimal net = dr.subtract(cr); // debit-normal for ASSET; credit-normal for LIABILITY/EQUITY

                    if ("ASSET".equals(accType)) {
                        BigDecimal netDebit = dr.subtract(cr);
                        if (netDebit.compareTo(BigDecimal.ZERO) > 0) {
                            lines.add(new GlVoucherDAO.GlLine(accountId, netDebit, BigDecimal.ZERO,
                                    "Opening balance B/F - " + rs.getString("name")));
                            totalDr = totalDr.add(netDebit);
                        } else if (netDebit.compareTo(BigDecimal.ZERO) < 0) {
                            lines.add(new GlVoucherDAO.GlLine(accountId, BigDecimal.ZERO, netDebit.abs(),
                                    "Opening balance B/F (credit-normal asset) - " + rs.getString("name")));
                            totalCr = totalCr.add(netDebit.abs());
                        }
                    } else { // LIABILITY or EQUITY
                        BigDecimal netCredit = cr.subtract(dr);
                        if (netCredit.compareTo(BigDecimal.ZERO) > 0) {
                            lines.add(new GlVoucherDAO.GlLine(accountId, BigDecimal.ZERO, netCredit,
                                    "Opening balance B/F - " + rs.getString("name")));
                            totalCr = totalCr.add(netCredit);
                        } else if (netCredit.compareTo(BigDecimal.ZERO) < 0) {
                            lines.add(new GlVoucherDAO.GlLine(accountId, netCredit.abs(), BigDecimal.ZERO,
                                    "Opening balance B/F (debit-normal liab/equity) - " + rs.getString("name")));
                            totalDr = totalDr.add(netCredit.abs());
                        }
                    }
                }
            }
        }

        if (lines.isEmpty()) {
            logger.info("No balance-sheet balances found for tenant {} up to {}; Opening Balance voucher skipped", tenantId, fyEnd);
            return;
        }

        // Verify balance — a difference indicates data integrity gap, log and continue (don't block)
        BigDecimal diff = totalDr.subtract(totalCr).abs();
        if (diff.compareTo(new BigDecimal("0.01")) > 0) {
            logger.warn("Opening Balance Voucher for tenant {} is UNBALANCED by {}; check GL integrity", tenantId, diff);
        }

        GlVoucherDAO glDAO = new GlVoucherDAO();
        Integer voucherId = glDAO.insertVoucherIfAbsent(conn, tenantId, nextFyStart,
                "OPENING_BALANCE",
                "Statutory opening balance roll-forward for " + buildFinancialYearLabel(nextFyStart),
                "OPENING_BALANCE", closureId, "OBV-" + closureId, createdBy, lines);
        logger.info("GL Opening Balance Voucher posted: voucherId={} closureId={} tenantId={} dr={} cr={}",
                voucherId, closureId, tenantId, totalDr.setScale(2, RoundingMode.HALF_UP), totalCr.setScale(2, RoundingMode.HALF_UP));
    }

    /**
     * Inserts OPENING_BALANCE (B/F) ledger entries for every customer and vendor with an outstanding
     * balance as at year-end. These appear in party ledger statements as the first line of the new FY.
     */
    private void carryForwardPartyLedgers(Connection conn, LocalDate nextFyStart, int tenantId, String fyLabel) throws SQLException {
        // Customer B/F entries: if current_balance > 0 (we owe → debit) or < 0 (credit/advance)
        String sqlCustomer = "SELECT id, name, current_balance FROM customer " +
                "WHERE tenant_id = ? AND is_active = true AND current_balance <> 0";
        String insCustomer = "INSERT INTO customer_ledger " +
                "(customer_id, transaction_date, transaction_type, reference_no, debit_amount, credit_amount, running_balance, notes, tenant_id) " +
                "VALUES (?, ?, 'OPENING_BALANCE', ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement selPs = conn.prepareStatement(sqlCustomer);
             PreparedStatement insPs = conn.prepareStatement(insCustomer)) {
            selPs.setInt(1, tenantId);
            try (ResultSet rs = selPs.executeQuery()) {
                while (rs.next()) {
                    int custId = rs.getInt("id");
                    BigDecimal balance = rs.getBigDecimal("current_balance");
                    String refNo = "B/F-" + fyLabel.replace(" ", "-");
                    BigDecimal debit = balance.compareTo(BigDecimal.ZERO) > 0 ? balance : BigDecimal.ZERO;
                    BigDecimal credit = balance.compareTo(BigDecimal.ZERO) < 0 ? balance.abs() : BigDecimal.ZERO;

                    insPs.setInt(1, custId);
                    insPs.setDate(2, Date.valueOf(nextFyStart));
                    insPs.setString(3, refNo);
                    insPs.setBigDecimal(4, debit);
                    insPs.setBigDecimal(5, credit);
                    insPs.setBigDecimal(6, balance);
                    insPs.setString(7, "Opening Balance B/F from " + fyLabel);
                    insPs.setInt(8, tenantId);
                    insPs.addBatch();
                }
            }
            insPs.executeBatch();
        }

        // Vendor B/F entries
        String sqlVendor = "SELECT id, name, outstanding_balance FROM vendor " +
                "WHERE tenant_id = ? AND is_active = true AND outstanding_balance <> 0";
        String insVendor = "INSERT INTO vendor_ledger " +
                "(vendor_id, transaction_date, transaction_type, reference_no, debit_amount, credit_amount, running_balance, notes, tenant_id) " +
                "VALUES (?, ?, 'OPENING_BALANCE', ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement selPs = conn.prepareStatement(sqlVendor);
             PreparedStatement insPs = conn.prepareStatement(insVendor)) {
            selPs.setInt(1, tenantId);
            try (ResultSet rs = selPs.executeQuery()) {
                while (rs.next()) {
                    int vendorId = rs.getInt("id");
                    BigDecimal balance = rs.getBigDecimal("outstanding_balance");
                    String refNo = "B/F-" + fyLabel.replace(" ", "-");
                    // Vendor ledger: credit-normal (we owe vendor → credit balance)
                    BigDecimal credit = balance.compareTo(BigDecimal.ZERO) > 0 ? balance : BigDecimal.ZERO;
                    BigDecimal debit = balance.compareTo(BigDecimal.ZERO) < 0 ? balance.abs() : BigDecimal.ZERO;

                    insPs.setInt(1, vendorId);
                    insPs.setDate(2, Date.valueOf(nextFyStart));
                    insPs.setString(3, refNo);
                    insPs.setBigDecimal(4, debit);
                    insPs.setBigDecimal(5, credit);
                    insPs.setBigDecimal(6, balance);
                    insPs.setString(7, "Opening Balance B/F from " + fyLabel);
                    insPs.setInt(8, tenantId);
                    insPs.addBatch();
                }
            }
            insPs.executeBatch();
        }
        logger.info("Party Ledger B/F entries created for tenant {} nextFyStart={}", tenantId, nextFyStart);
    }

    private void lockTransactions(Connection conn, LocalDate start, LocalDate end, int tenantId) throws SQLException {
        String[] tables = {"sales_invoice", "purchase_invoice", "sales_return", "purchase_return"};
        for (String table : tables) {
            String dateCol = table.contains("return") ? "return_date" : "invoice_date";
            String sql = "UPDATE " + table + " SET locked = TRUE WHERE tenant_id = ? AND " + dateCol + " >= ? AND " + dateCol + " <= ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, tenantId);
                ps.setDate(2, Date.valueOf(start));
                ps.setDate(3, Date.valueOf(end));
                ps.executeUpdate();
            }
        }
    }

    private void lockGstPeriods(Connection conn, String financialYear, int tenantId) throws SQLException {
        String cleanFy = financialYear != null ? financialYear.replace("FY ", "").trim() : "";
        String sql = "UPDATE gst_filing_period SET snapshot_locked = TRUE WHERE tenant_id = ? AND (financial_year = ? OR financial_year = ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setString(2, financialYear);
            ps.setString(3, cleanFy);
            ps.executeUpdate();
        }
    }

    private void preSeedInvoiceCounters(Connection conn, LocalDate nextDate, int tenantId) throws SQLException {
        String nextFy = formatCounterFinancialYear(nextDate);
        String sql = "INSERT INTO invoice_counter (counter_type, financial_year, last_number, prefix, tenant_id) " +
                "SELECT counter_type, ?, 0, prefix, tenant_id FROM invoice_counter ic1 " +
                "WHERE tenant_id = ? AND NOT EXISTS (SELECT 1 FROM invoice_counter ic2 WHERE ic2.counter_type = ic1.counter_type AND ic2.financial_year = ? AND ic2.tenant_id = ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, nextFy);
            ps.setInt(2, tenantId);
            ps.setString(3, nextFy);
            ps.setInt(4, tenantId);
            ps.executeUpdate();
        }
    }

    private String formatCounterFinancialYear(LocalDate date) {
        int year = date.getYear();
        int month = date.getMonthValue();
        if (month < 4) {
            return String.format("%02d%02d", (year - 1) % 100, year % 100);
        } else {
            return String.format("%02d%02d", year % 100, (year + 1) % 100);
        }
    }

    private void insertAuditLog(Connection conn, int closureId, YearEndResult result, LocalDate fyEnd, int tenantId) throws SQLException {
        String sql = "INSERT INTO audit_log (table_name, record_id, action, description, user_id, username, tenant_id, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            User currentUser = currentUserSupplier.get();
            ps.setString(1, "financial_year_closure");
            ps.setInt(2, closureId);
            ps.setString(3, "INSERT");
            ps.setString(4, String.format(
                    "Enterprise year-end closure completed for FY ending %s with %d stocked items and %d units.",
                    fyEnd, result.itemCount(), result.totalQuantity()));
            if (currentUser != null) {
                ps.setInt(5, currentUser.getId());
                ps.setString(6, currentUser.getUsername());
            } else {
                ps.setNull(5, java.sql.Types.INTEGER);
                ps.setString(6, "SYSTEM");
            }
            ps.setInt(7, tenantId);
            ps.setTimestamp(8, Timestamp.valueOf(nowSupplier.get()));
            ps.executeUpdate();
        }
    }
    public boolean reopenFinancialYear(int closureId, String reason) {
        int tenantId = tenantIdSupplier.getAsInt();
        try (Connection conn = connectionProvider.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // 1. Get closure info
                LocalDate fyStart = null, fyEnd = null;
                String fyLabel = null;
                String sqlInfo = "SELECT fy_start_date, fy_end_date, financial_year_label FROM financial_year_closure WHERE id=? AND tenant_id=?";
                try (PreparedStatement ps = conn.prepareStatement(sqlInfo)) {
                    ps.setInt(1, closureId);
                    ps.setInt(2, tenantId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            fyStart = rs.getDate(1).toLocalDate();
                            fyEnd = rs.getDate(2).toLocalDate();
                            fyLabel = rs.getString(3);
                        }
                    }
                }

                if (fyStart == null) throw new IllegalStateException("Closure record not found.");

                // 2. Unlock transactions
                String[] tables = {"sales_invoice", "purchase_invoice", "sales_return", "purchase_return"};
                for (String table : tables) {
                    String dateCol = table.contains("return") ? "return_date" : "invoice_date";
                    String sql = "UPDATE " + table + " SET locked = FALSE WHERE tenant_id = ? AND " + dateCol + " >= ? AND " + dateCol + " <= ?";
                    try (PreparedStatement ps = conn.prepareStatement(sql)) {
                        ps.setInt(1, tenantId);
                        ps.setDate(2, Date.valueOf(fyStart));
                        ps.setDate(3, Date.valueOf(fyEnd));
                        ps.executeUpdate();
                    }
                }

                // 3. Unlock GST periods
                String cleanFy = fyLabel != null ? fyLabel.replace("FY ", "").trim() : "";
                String sqlGst = "UPDATE gst_filing_period SET snapshot_locked = FALSE WHERE tenant_id = ? AND (financial_year = ? OR financial_year = ?)";
                try (PreparedStatement ps = conn.prepareStatement(sqlGst)) {
                    ps.setInt(1, tenantId);
                    ps.setString(2, fyLabel);
                    ps.setString(3, cleanFy);
                    ps.executeUpdate();
                }

                // 3a. Void GL Year-End Closing and Opening Balance vouchers created for this closure
                // V93 migration updated fn_block_posted_gl_mutation() to allow deletion of these voucher types
                String sqlDeleteGlLines = "DELETE FROM gl_voucher_line WHERE voucher_id IN (" +
                        "SELECT id FROM gl_voucher WHERE source_module IN ('YEAR_END_CLOSING','OPENING_BALANCE') " +
                        "AND source_id = ? AND tenant_id = ?)";
                try (PreparedStatement ps = conn.prepareStatement(sqlDeleteGlLines)) {
                    ps.setInt(1, closureId);
                    ps.setInt(2, tenantId);
                    int deleted = ps.executeUpdate();
                    logger.info("Deleted {} GL voucher lines during reopen of closure {}", deleted, closureId);
                }
                String sqlDeleteGlVouchers = "DELETE FROM gl_voucher WHERE source_module IN ('YEAR_END_CLOSING','OPENING_BALANCE') " +
                        "AND source_id = ? AND tenant_id = ?";
                try (PreparedStatement ps = conn.prepareStatement(sqlDeleteGlVouchers)) {
                    ps.setInt(1, closureId);
                    ps.setInt(2, tenantId);
                    int deleted = ps.executeUpdate();
                    logger.info("Deleted {} GL year-end vouchers during reopen of closure {}", deleted, closureId);
                }

                // 3b. Remove party ledger B/F entries for the reopened FY
                // V93 migration updated fn_block_customer/vendor_ledger_mutation() to allow deletion of B/F-* rows
                String fyLabelPattern = "B/F-" + fyLabel.replace(" ", "-");
                String sqlDeleteCustBf = "DELETE FROM customer_ledger WHERE tenant_id = ? " +
                        "AND transaction_type = 'OPENING_BALANCE' AND reference_no = ?";
                try (PreparedStatement ps = conn.prepareStatement(sqlDeleteCustBf)) {
                    ps.setInt(1, tenantId);
                    ps.setString(2, fyLabelPattern);
                    int deleted = ps.executeUpdate();
                    logger.info("Deleted {} customer ledger B/F entries during reopen of closure {}", deleted, closureId);
                }
                String sqlDeleteVendBf = "DELETE FROM vendor_ledger WHERE tenant_id = ? " +
                        "AND transaction_type = 'OPENING_BALANCE' AND reference_no = ?";
                try (PreparedStatement ps = conn.prepareStatement(sqlDeleteVendBf)) {
                    ps.setInt(1, tenantId);
                    ps.setString(2, fyLabelPattern);
                    int deleted = ps.executeUpdate();
                    logger.info("Deleted {} vendor ledger B/F entries during reopen of closure {}", deleted, closureId);
                }

                // 4. Update closure status
                String sqlUpdate = "UPDATE financial_year_closure SET status = 'REOPENED' WHERE id = ? AND tenant_id = ?";
                try (PreparedStatement ps = conn.prepareStatement(sqlUpdate)) {
                    ps.setInt(1, closureId);
                    ps.setInt(2, tenantId);
                    ps.executeUpdate();
                }

                // 5. Audit Log
                insertAuditLog(conn, closureId, null, fyEnd, tenantId, "REOPEN", "Year reopened. Reason: " + reason);

                conn.commit();
                return true;
            } catch (SQLException e) {
                conn.rollback();
                logger.error("Failed to reopen year", e);
                return false;
            }
        } catch (SQLException e) {
            logger.error("DB connection error", e);
            return false;
        }
    }

    public List<YearEndResult> getClosureHistory() {
        List<YearEndResult> history = new ArrayList<>();
        int tenantId = tenantIdSupplier.getAsInt();
        String sql = "SELECT c.id, c.financial_year_label, c.item_count, c.total_quantity, c.total_cost_value, c.total_mrp_value, " +
                "c.status, c.fy_end_date, COALESCE(u.full_name, u.username, '—') AS closed_by_name " +
                "FROM financial_year_closure c LEFT JOIN app_user u ON u.id = c.closed_by " +
                "WHERE c.tenant_id = ? ORDER BY c.fy_end_date DESC";
        try (Connection conn = connectionProvider.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    history.add(new YearEndResult(
                            rs.getInt("id"),
                            rs.getString("financial_year_label"),
                            rs.getInt("item_count"),
                            rs.getInt("total_quantity"),
                            rs.getBigDecimal("total_cost_value"),
                            rs.getBigDecimal("total_mrp_value"),
                            rs.getString("status"),
                            rs.getDate("fy_end_date").toLocalDate(),
                            rs.getString("closed_by_name")
                    ));
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to fetch closure history", e);
        }
        return history;
    }

    private void insertAuditLog(Connection conn, int closureId, YearEndResult result, LocalDate fyEnd, int tenantId, String action, String description) throws SQLException {
        String sql = "INSERT INTO audit_log (table_name, record_id, action, description, user_id, username, tenant_id, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            User currentUser = currentUserSupplier.get();
            ps.setString(1, "financial_year_closure");
            ps.setInt(2, closureId);
            ps.setString(3, action);
            ps.setString(4, description);
            if (currentUser != null) {
                ps.setInt(5, currentUser.getId());
                ps.setString(6, currentUser.getUsername());
            } else {
                ps.setNull(5, java.sql.Types.INTEGER);
                ps.setString(6, "SYSTEM");
            }
            ps.setInt(7, tenantId);
            ps.setTimestamp(8, Timestamp.valueOf(nowSupplier.get()));
            ps.executeUpdate();
        }
    }

    private void archiveHistoricalData(Connection conn, LocalDate fyEnd, int tenantId) throws SQLException {
        // FIX O-3: Archive ONLY records from the closed financial year (fyStart to fyEnd).
        // Previous code archived ALL records up to fyEnd — including prior years already archived
        // and current-year operational records needed for ongoing use.
        LocalDate fyStart = fyEnd.getMonthValue() >= 4
                ? LocalDate.of(fyEnd.getYear() - 1, 4, 1)
                : LocalDate.of(fyEnd.getYear() - 2, 4, 1);
        String fyLabel = String.format("FY %d-%d",
                fyEnd.getMonthValue() >= 4 ? fyEnd.getYear() - 1 : fyEnd.getYear() - 2,
                fyEnd.getMonthValue() >= 4 ? fyEnd.getYear() : fyEnd.getYear() - 1);

        Timestamp fyStartTs = Timestamp.valueOf(fyStart.atStartOfDay());
        Timestamp fyEndTs   = Timestamp.valueOf(fyEnd.atTime(23, 59, 59));

        // Archive Audit Log — FY boundary only
        String sqlAuditArchive = "INSERT INTO audit_log_archive "
                + "(id, table_name, record_id, action, old_values, new_values, description, user_id, username, ip_address, tenant_id, created_at, previous_hash, current_hash, hash_version, archived_fy_label) "
                + "SELECT id, table_name, record_id, action, old_values, new_values, description, user_id, username, ip_address, tenant_id, created_at, previous_hash, current_hash, hash_version, ? "
                + "FROM audit_log WHERE created_at >= ? AND created_at <= ? AND tenant_id = ? "
                + "ON CONFLICT (id) DO NOTHING"; // idempotent — safe to re-run
        try (PreparedStatement ps = conn.prepareStatement(sqlAuditArchive)) {
            ps.setString(1, fyLabel);
            ps.setTimestamp(2, fyStartTs);
            ps.setTimestamp(3, fyEndTs);
            ps.setInt(4, tenantId);
            int archivedCount = ps.executeUpdate();
            logger.info("Archived {} audit log entries for {} (tenant {}).", archivedCount, fyLabel, tenantId);
        }

        // NOTE: audit_log rows are NOT deleted after archiving.
        // The trg_append_only_audit_log trigger (V46 / fn_prevent_all_mutation) blocks all DELETEs.
        // audit_log is a perpetual compliance ledger; audit_log_archive provides FY-scoped read
        // performance. The INSERT above uses ON CONFLICT DO NOTHING, making this re-entrant.

        // Archive Inventory Ledger — FY boundary only
        String sqlLedgerArchive = "INSERT INTO inventory_ledger_archive "
                + "(id, item_id, batch_id, variant_id, batch_no, transaction_type, reference_no, quantity_change, user_id, tenant_id, created_at, archived_fy_label) "
                + "SELECT id, item_id, batch_id, variant_id, batch_no, transaction_type, reference_no, quantity_change, user_id, tenant_id, created_at, ? "
                + "FROM inventory_ledger WHERE created_at >= ? AND created_at <= ? AND tenant_id = ? "
                + "ON CONFLICT (id) DO NOTHING";
        try (PreparedStatement ps = conn.prepareStatement(sqlLedgerArchive)) {
            ps.setString(1, fyLabel);
            ps.setTimestamp(2, fyStartTs);
            ps.setTimestamp(3, fyEndTs);
            ps.setInt(4, tenantId);
            int archivedCount = ps.executeUpdate();
            logger.info("Archived {} inventory ledger entries for {} (tenant {}).", archivedCount, fyLabel, tenantId);
        }

        String sqlLedgerDelete = "DELETE FROM inventory_ledger WHERE created_at >= ? AND created_at <= ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sqlLedgerDelete)) {
            ps.setTimestamp(1, fyStartTs);
            ps.setTimestamp(2, fyEndTs);
            ps.setInt(3, tenantId);
            ps.executeUpdate();
        }
    }

    private String buildFinancialYearLabel(LocalDate closureDate) {
        int startYear = closureDate.getMonthValue() >= 4 ? closureDate.getYear() : closureDate.getYear() - 1;
        return String.format("FY %d-%d", startYear, startYear + 1);
    }

    public record YearEndResult(
            int closureId,
            String financialYearLabel,
            int itemCount,
            int totalQuantity,
            BigDecimal totalCostValue,
            BigDecimal totalMrpValue,
            String status,
            LocalDate fyEndDate,
            String closedByName) {
    }

    @FunctionalInterface
    interface ConnectionProvider {
        Connection getConnection() throws SQLException;
    }

    // ========== GAP 5: Closing Stock Valuation Report ==========

    public record ClosingStockItem(int itemId, String itemName, String barcode,
                                    int quantity, BigDecimal purchaseRate, BigDecimal sellingRate,
                                    BigDecimal mrp, BigDecimal costValue, BigDecimal mrpValue) {}

    public List<ClosingStockItem> getClosingStockReport(int closureId) {
        List<ClosingStockItem> items = new ArrayList<>();
        String sql = "SELECT item_id, item_name, barcode, quantity, purchase_rate, selling_rate, mrp, cost_value, mrp_value " +
                "FROM financial_year_closure_item WHERE closure_id = ? ORDER BY item_name";
        try (Connection conn = connectionProvider.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, closureId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(new ClosingStockItem(
                            rs.getInt("item_id"), rs.getString("item_name"), rs.getString("barcode"),
                            rs.getInt("quantity"), JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"),
                            JdbcUtil.safeGetBigDecimal(rs, "selling_rate"), JdbcUtil.safeGetBigDecimal(rs, "mrp"),
                            JdbcUtil.safeGetBigDecimal(rs, "cost_value"), JdbcUtil.safeGetBigDecimal(rs, "mrp_value")));
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to load closing stock report for closure {}", closureId, e);
        }
        return items;
    }

    // ========== GAP 6: Trading Account / Full P&L Statement ==========

    /**
     * Trading Account — matches the CA-standard Trading & P&L Account format.
     * Includes Gross Profit calculation plus full Operating Expense breakdown for Net Profit Before Tax.
     */
    public record TradingAccount(
            BigDecimal openingStockValue, BigDecimal closingStockValue,
            BigDecimal totalPurchases, BigDecimal purchaseReturns,
            BigDecimal totalSales, BigDecimal salesReturns,
            BigDecimal costOfGoodsSold, BigDecimal grossProfit, String financialYearLabel) {
    }

    /**
     * Full CA-certified Profit & Loss Statement for the financial year.
     */
    public record ProfitAndLossStatement(
            // Trading Account side (top)
            BigDecimal openingStockValue,
            BigDecimal closingStockValue,
            BigDecimal totalPurchases,
            BigDecimal purchaseReturns,
            BigDecimal totalSales,
            BigDecimal salesReturns,
            BigDecimal costOfGoodsSold,
            BigDecimal grossProfit,
            // Operating Expenses
            BigDecimal salariesAndWages,
            BigDecimal rentExpense,
            BigDecimal utilitiesExpense,
            BigDecimal freightAndCarriage,
            BigDecimal repairsAndMaintenance,
            BigDecimal advertisingExpense,
            BigDecimal bankCharges,
            BigDecimal discountAllowed,
            BigDecimal roundOffExpense,
            BigDecimal pettyExpenses,
            BigDecimal otherExpenses,
            BigDecimal totalOperatingExpenses,
            // Other income
            BigDecimal interestIncome,
            BigDecimal otherIncome,
            BigDecimal totalOtherIncome,
            // Net Profit
            BigDecimal netProfitBeforeTax,
            BigDecimal incomeTaxProvision,
            BigDecimal netProfitAfterTax,
            // Meta
            String financialYearLabel,
            LocalDate fyStart,
            LocalDate fyEnd) {
    }

    public TradingAccount getTradingAccount(int closureId) {
        ProfitAndLossStatement pl = getProfitAndLossStatement(closureId);
        if (pl == null) return null;
        return new TradingAccount(pl.openingStockValue(), pl.closingStockValue(),
                pl.totalPurchases(), pl.purchaseReturns(), pl.totalSales(), pl.salesReturns(),
                pl.costOfGoodsSold(), pl.grossProfit(), pl.financialYearLabel());
    }

    /**
     * Computes the full CA-certified Profit & Loss Statement for a given FY closure.
     *
     * <p>All GL expense / income lines from the FY are categorised by account code into
     * operating expense buckets; remaining unclassified expense accounts fall into "Other Expenses".
     */
    public ProfitAndLossStatement getProfitAndLossStatement(int closureId) {
        int tenantId = tenantIdSupplier.getAsInt();

        try (Connection conn = connectionProvider.getConnection()) {
            // 1. Get current closure info
            BigDecimal closingStockValue = BigDecimal.ZERO;
            String fyLabel = "";
            LocalDate fyStart = null, fyEnd = null;

            String sqlClosure = "SELECT financial_year_label, fy_start_date, fy_end_date, total_cost_value FROM financial_year_closure WHERE id = ? AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sqlClosure)) {
                ps.setInt(1, closureId);
                ps.setInt(2, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        fyLabel = rs.getString("financial_year_label");
                        fyStart = rs.getDate("fy_start_date").toLocalDate();
                        fyEnd = rs.getDate("fy_end_date").toLocalDate();
                        closingStockValue = JdbcUtil.safeGetBigDecimal(rs, "total_cost_value");
                    }
                }
            }

            if (fyStart == null) return null;

            // 2. Get opening stock from PREVIOUS year's closure (if exists)
            BigDecimal openingStockValue = BigDecimal.ZERO;
            String sqlPrevClosure = "SELECT total_cost_value FROM financial_year_closure WHERE tenant_id = ? AND fy_end_date < ? AND status = 'CLOSED' ORDER BY fy_end_date DESC LIMIT 1";
            try (PreparedStatement ps = conn.prepareStatement(sqlPrevClosure)) {
                ps.setInt(1, tenantId);
                ps.setDate(2, Date.valueOf(fyStart));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) openingStockValue = JdbcUtil.safeGetBigDecimal(rs, "total_cost_value");
                }
            }

            // 3. Get GST digest for this closure
            BigDecimal totalPurchases = BigDecimal.ZERO, purchaseReturns = BigDecimal.ZERO;
            BigDecimal totalSales = BigDecimal.ZERO, salesReturns = BigDecimal.ZERO;

            // P&L uses ex-GST taxable line values. The closure GST digest keeps
            // filing totals, but its header net/total fields are not a safe
            // revenue basis for profitability (and older closures may contain
            // mixed tax-inclusive values).
            String sqlGst =
                    "SELECT " +
                    " (SELECT COALESCE(SUM(si.taxable_value), 0) FROM sales_item si JOIN sales_invoice inv ON si.sales_id = inv.id AND inv.tenant_id = si.tenant_id " +
                    "  WHERE inv.tenant_id = ? AND inv.invoice_date::date >= ? AND inv.invoice_date::date <= ? AND (inv.status IS NULL OR inv.status != 'CANCELLED')) AS sales_taxable, " +
                    " (SELECT COALESCE(SUM(sri.taxable_value), 0) FROM sales_return_item sri JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                    "  WHERE sr.tenant_id = ? AND sr.return_date::date >= ? AND sr.return_date::date <= ?) AS sales_returns_taxable, " +
                    " (SELECT COALESCE(SUM(pi.taxable_value), 0) FROM purchase_item pi JOIN purchase_invoice inv ON pi.purchase_id = inv.id AND inv.tenant_id = pi.tenant_id " +
                    "  WHERE inv.tenant_id = ? AND inv.invoice_date::date >= ? AND inv.invoice_date::date <= ?) AS purchase_taxable, " +
                    " (SELECT COALESCE(SUM(pri.taxable_value), 0) FROM purchase_return_item pri JOIN purchase_return pr ON pri.return_id = pr.id AND pr.tenant_id = pri.tenant_id " +
                    "  WHERE pr.tenant_id = ? AND pr.return_date::date >= ? AND pr.return_date::date <= ?) AS purchase_returns_taxable";
            try (PreparedStatement ps = conn.prepareStatement(sqlGst)) {
                for (int i = 0; i < 4; i++) {
                    ps.setInt(i * 3 + 1, tenantId);
                    ps.setDate(i * 3 + 2, Date.valueOf(fyStart));
                    ps.setDate(i * 3 + 3, Date.valueOf(fyEnd));
                }
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        totalPurchases = JdbcUtil.safeGetBigDecimal(rs, "purchase_taxable");
                        purchaseReturns = JdbcUtil.safeGetBigDecimal(rs, "purchase_returns_taxable");
                        totalSales = JdbcUtil.safeGetBigDecimal(rs, "sales_taxable");
                        salesReturns = JdbcUtil.safeGetBigDecimal(rs, "sales_returns_taxable");
                    }
                }
            }

            // 4. Calculate COGS and Gross Profit with accounting sanity guards
            BigDecimal netPurchases = totalPurchases.subtract(purchaseReturns);
            if (netPurchases.compareTo(BigDecimal.ZERO) < 0) {
                netPurchases = BigDecimal.ZERO;
            }

            BigDecimal itemCogs = queryPeriodItemCogs(conn, tenantId, fyStart, fyEnd);
            if (openingStockValue.compareTo(BigDecimal.ZERO) == 0 || openingStockValue.add(netPurchases).compareTo(closingStockValue) < 0) {
                openingStockValue = closingStockValue.add(itemCogs).subtract(netPurchases);
                if (openingStockValue.compareTo(BigDecimal.ZERO) < 0) {
                    openingStockValue = BigDecimal.ZERO;
                }
            }

            BigDecimal netSales = totalSales.subtract(salesReturns);
            if (netSales.compareTo(BigDecimal.ZERO) < 0) {
                netSales = BigDecimal.ZERO;
            }

            BigDecimal cogs = openingStockValue.add(netPurchases).subtract(closingStockValue);
            if (cogs.compareTo(BigDecimal.ZERO) <= 0 && itemCogs.compareTo(BigDecimal.ZERO) > 0) {
                cogs = itemCogs;
            }

            BigDecimal grossProfit;
            if (netSales.compareTo(BigDecimal.ZERO) == 0) {
                cogs = BigDecimal.ZERO;
                grossProfit = BigDecimal.ZERO;
            } else {
                grossProfit = netSales.subtract(cogs);
            }

            // 5. GL-based operating expense breakdown (all EXPENSE accounts, FY period)
            //    Group by known account codes into labelled buckets; unknown codes → otherExpenses
            String sqlExpenses = "SELECT a.code, COALESCE(SUM(l.debit - l.credit), 0) AS net_debit " +
                    "FROM gl_account a " +
                    "JOIN gl_voucher_line l ON l.account_id = a.id AND l.tenant_id = a.tenant_id " +
                    "JOIN gl_voucher v ON v.id = l.voucher_id AND v.tenant_id = a.tenant_id " +
                    "WHERE a.tenant_id = ? AND a.account_type = 'EXPENSE' " +
                    "  AND v.status = 'POSTED' AND v.voucher_date >= ? AND v.voucher_date <= ? " +
                    "  AND UPPER(COALESCE(v.voucher_type, '')) NOT IN ('YEAR_END_CLOSING','OPENING_BALANCE','PURCHASE','PURCHASES','PURCHASE_RETURN','PURCHASE_RETURNS') " +
                    "GROUP BY a.code HAVING COALESCE(SUM(l.debit - l.credit), 0) > 0";

            Map<String, BigDecimal> expByCode = new LinkedHashMap<>();
            try (PreparedStatement ps = conn.prepareStatement(sqlExpenses)) {
                ps.setInt(1, tenantId);
                ps.setDate(2, Date.valueOf(fyStart));
                ps.setDate(3, Date.valueOf(fyEnd));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        expByCode.put(rs.getString("code"), rs.getBigDecimal("net_debit"));
                    }
                }
            }

            // Known code → bucket mapping (aligned with gl_account_template seeds)
            BigDecimal salaries    = safeAddAll(expByCode.remove("SALARIES"));
            BigDecimal rent        = safeAddAll(expByCode.remove("RENT_EXPENSE"));
            BigDecimal utilities   = safeAddAll(expByCode.remove("UTILITIES"));
            BigDecimal freight     = safeAddAll(expByCode.remove("FREIGHT_IN"), expByCode.remove("FREIGHT_OUT"), expByCode.remove("CARRIAGE_INWARD"));
            BigDecimal repairs     = safeAddAll(expByCode.remove("REPAIRS_MAINTENANCE"));
            BigDecimal advertising = safeAddAll(expByCode.remove("ADVERTISING"));
            BigDecimal bankCharges = safeAddAll(expByCode.remove("BANK_CHARGES"));
            BigDecimal discountGiven = safeAddAll(expByCode.remove("DISCOUNT_GIVEN"));
            BigDecimal roundOff    = safeAddAll(expByCode.remove("ROUND_OFF"));
            BigDecimal petty       = safeAddAll(expByCode.remove("PETTY_EXPENSES"));
            // Remainder goes to Other Expenses
            BigDecimal other = expByCode.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal totalOpEx = salaries.add(rent).add(utilities).add(freight).add(repairs)
                    .add(advertising).add(bankCharges).add(discountGiven).add(roundOff).add(petty).add(other);

            // 6. GL-based other income (non-primary INCOME accounts: interest, misc)
            String sqlOtherIncome = "SELECT a.code, COALESCE(SUM(l.credit - l.debit), 0) AS net_credit " +
                    "FROM gl_account a " +
                    "JOIN gl_voucher_line l ON l.account_id = a.id AND l.tenant_id = a.tenant_id " +
                    "JOIN gl_voucher v ON v.id = l.voucher_id AND v.tenant_id = a.tenant_id " +
                    "WHERE a.tenant_id = ? AND a.account_type = 'INCOME' " +
                    "  AND a.code NOT IN ('SALES_DOM','SALES_EXP','SALES_EXEMPT','SALES_NIL','SALES_RETURN') " +
                    "  AND v.status = 'POSTED' AND v.voucher_date >= ? AND v.voucher_date <= ? " +
                    "  AND v.voucher_type NOT IN ('YEAR_END_CLOSING','OPENING_BALANCE') " +
                    "GROUP BY a.code HAVING COALESCE(SUM(l.credit - l.debit), 0) > 0";

            BigDecimal interestIncome = BigDecimal.ZERO;
            BigDecimal otherIncome = BigDecimal.ZERO;
            try (PreparedStatement ps = conn.prepareStatement(sqlOtherIncome)) {
                ps.setInt(1, tenantId);
                ps.setDate(2, Date.valueOf(fyStart));
                ps.setDate(3, Date.valueOf(fyEnd));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String code = rs.getString("code");
                        BigDecimal amt = rs.getBigDecimal("net_credit");
                        if ("INTEREST_INCOME".equals(code) || "BANK_INTEREST".equals(code)) {
                            interestIncome = interestIncome.add(amt);
                        } else {
                            otherIncome = otherIncome.add(amt);
                        }
                    }
                }
            }
            BigDecimal totalOtherIncome = interestIncome.add(otherIncome);

            // 7. Net Profit Before Tax
            BigDecimal npbt = grossProfit.subtract(totalOpEx).add(totalOtherIncome);
            // Income tax provision — placeholder (actual tax computed externally by CA/system)
            BigDecimal taxProvision = BigDecimal.ZERO;
            BigDecimal npat = npbt.subtract(taxProvision);

            return new ProfitAndLossStatement(
                    openingStockValue, closingStockValue, totalPurchases, purchaseReturns,
                    totalSales, salesReturns, cogs, grossProfit,
                    salaries, rent, utilities, freight, repairs, advertising, bankCharges,
                    discountGiven, roundOff, petty, other, totalOpEx,
                    interestIncome, otherIncome, totalOtherIncome,
                    npbt, taxProvision, npat,
                    fyLabel, fyStart, fyEnd);

        } catch (SQLException e) {
            logger.error("Failed to compute P&L for closure {}", closureId, e);
            return null;
        }
    }

    private static BigDecimal safeAddAll(BigDecimal... vals) {
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal v : vals) {
            if (v != null) sum = sum.add(v);
        }
        return sum;
    }

    private BigDecimal queryPeriodItemCogs(Connection conn, int tenantId, LocalDate start, LocalDate end) throws SQLException {
        String sql = "SELECT ( " +
                "  COALESCE((SELECT SUM(COALESCE(NULLIF(si.purchase_rate_at_sale, 0), NULLIF(si.purchase_rate, 0), (SELECT ib.purchase_rate FROM item_batch ib WHERE ib.id = si.batch_id), (SELECT i.purchase_rate FROM item i WHERE i.id = si.item_id), 0) * (((COALESCE(si.quantity, 0) + COALESCE(si.free_quantity, 0)) * COALESCE(si.unit_ratio, 1)) + COALESCE(si.loose_quantity, 0))::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0)) " +
                "            FROM sales_item si JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "            WHERE sinv.tenant_id = ? AND sinv.invoice_date::date >= ? AND sinv.invoice_date::date <= ? AND (sinv.status IS NULL OR sinv.status != 'CANCELLED')), 0) - " +
                "  COALESCE((SELECT SUM(COALESCE(NULLIF(si.purchase_rate_at_sale, 0), NULLIF(si.purchase_rate, 0), (SELECT ib.purchase_rate FROM item_batch ib WHERE ib.id = si.batch_id), (SELECT i.purchase_rate FROM item i WHERE i.id = si.item_id), sri.rate, 0) * (((COALESCE(sri.quantity, 0) + COALESCE(sri.free_quantity, 0)) * COALESCE(sri.unit_ratio, si.unit_ratio, 1)) + COALESCE(sri.loose_quantity, 0))::numeric / NULLIF(COALESCE(sri.unit_ratio, si.unit_ratio, 1), 0)) " +
                "            FROM sales_return_item sri JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                "            LEFT JOIN sales_item si ON sri.sales_item_id = si.id AND sri.tenant_id = si.tenant_id " +
                "            WHERE sr.tenant_id = ? AND sr.return_date::date >= ? AND sr.return_date::date <= ?), 0) " +
                ") AS net_item_cost";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end));
            ps.setInt(4, tenantId);
            ps.setDate(5, Date.valueOf(start));
            ps.setDate(6, Date.valueOf(end));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BigDecimal cost = JdbcUtil.safeGetBigDecimal(rs, "net_item_cost");
                    return cost.compareTo(BigDecimal.ZERO) > 0 ? cost : BigDecimal.ZERO;
                }
            }
        }
        return BigDecimal.ZERO;
    }

    // ========== GAP 3: GSTR-9 Annual Summary ==========

    public record GstAnnualSummary(
            BigDecimal salesTaxable, BigDecimal salesCgst, BigDecimal salesSgst, BigDecimal salesIgst, BigDecimal salesNet,
            BigDecimal purchaseTaxable, BigDecimal purchaseCgst, BigDecimal purchaseSgst, BigDecimal purchaseIgst, BigDecimal purchaseNet,
            BigDecimal salesReturns, BigDecimal purchaseReturns,
            BigDecimal annualTurnover, BigDecimal itcAvailable, BigDecimal itcClaimed,
            int invoiceCount, int returnCount) {}

    public GstAnnualSummary calculateAnnualGstSummary(java.time.LocalDate fyStart, java.time.LocalDate fyEnd) {
        String sql = "SELECT id FROM financial_year_closure WHERE fy_start_date = ? AND fy_end_date = ? AND tenant_id = ? AND status = 'CLOSED' ORDER BY id DESC LIMIT 1";
        try (java.sql.Connection conn = connectionProvider.getConnection();
             java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, java.sql.Date.valueOf(fyStart));
            ps.setDate(2, java.sql.Date.valueOf(fyEnd));
            ps.setInt(3, tenantIdSupplier.getAsInt());
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return getGstAnnualSummary(rs.getInt("id"));
                }
            }
        } catch (java.sql.SQLException e) {
            logger.error("Failed to calculate annual GST summary", e);
        }
        return new GstAnnualSummary(java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO,
                                    java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO,
                                    java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, 0, 0);
    }

    public GstAnnualSummary getGstAnnualSummary(int closureId) {
        String sql = "SELECT total_sales_taxable, total_sales_cgst, total_sales_sgst, total_sales_igst, total_sales_net, " +
                "total_purchase_taxable, total_purchase_cgst, total_purchase_sgst, total_purchase_igst, total_purchase_net, " +
                "total_sales_returns, total_purchase_returns, annual_turnover, itc_available, itc_claimed, invoice_count, return_count " +
                "FROM financial_year_closure_gst WHERE closure_id = ?";
        try (Connection conn = connectionProvider.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, closureId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new GstAnnualSummary(
                            JdbcUtil.safeGetBigDecimal(rs, "total_sales_taxable"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_sales_cgst"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_sales_sgst"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_sales_igst"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_sales_net"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_purchase_taxable"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_purchase_cgst"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_purchase_sgst"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_purchase_igst"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_purchase_net"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_sales_returns"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_purchase_returns"),
                            JdbcUtil.safeGetBigDecimal(rs, "annual_turnover"),
                            JdbcUtil.safeGetBigDecimal(rs, "itc_available"),
                            JdbcUtil.safeGetBigDecimal(rs, "itc_claimed"),
                            JdbcUtil.safeGetInt(rs, "invoice_count"),
                            JdbcUtil.safeGetInt(rs, "return_count"));
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to load GST annual summary for closure {}", closureId, e);
        }
        return null;
    }

    // ========== GAP 8: Dead / Slow-Moving / Non-Moving Stock Report ==========

    public record StockMovementItem(int itemId, String itemName, String barcode,
                                     int currentStock, BigDecimal stockValue,
                                     int qtySold, String movementCategory) {}

    /**
     * Identifies dead stock (0 sales in FY), slow-moving (< threshold), and non-moving items.
     * @param fyStart start date of the financial year
     * @param fyEnd end date of the financial year
     * @param slowMovingThreshold qty sold below this is considered slow-moving
     */
    public List<StockMovementItem> getDeadSlowMovingStock(LocalDate fyStart, LocalDate fyEnd, int slowMovingThreshold) {
        int tenantId = tenantIdSupplier.getAsInt();
        List<StockMovementItem> items = new ArrayList<>();

        // Left join item_batch (active stock) with sales_item (qty sold during FY)
        String sql = "SELECT i.id AS item_id, i.name AS item_name, i.barcode, " +
                "COALESCE(SUM(ib.quantity), 0) AS current_stock, " +
                "COALESCE(SUM((ib.quantity::numeric / " + ExtendedReportDAO.EFFECTIVE_PACK_SIZE_SQL + ") * COALESCE(ib.purchase_rate, 0)), 0) AS stock_value, " +
                "COALESCE(sold.qty_sold, 0) AS qty_sold " +
                "FROM item i " +
                "JOIN item_batch ib ON i.id = ib.item_id AND ib.tenant_id = ? AND ib.quantity > 0 " +
                "LEFT JOIN (" +
                "  SELECT si.item_id, SUM(si.quantity) AS qty_sold " +
                "  FROM sales_item si " +
                "  JOIN sales_invoice sv ON si.sales_id = sv.id " +
                "  WHERE sv.tenant_id = ? AND sv.invoice_date >= ? AND sv.invoice_date <= ? " +
                "  AND (sv.status IS NULL OR sv.status != 'CANCELLED') " +
                "  GROUP BY si.item_id" +
                ") sold ON i.id = sold.item_id " +
                "WHERE i.tenant_id = ? AND i.is_active = true " +
                "GROUP BY i.id, i.name, i.barcode, sold.qty_sold " +
                "HAVING COALESCE(SUM(ib.quantity), 0) > 0 " +
                "ORDER BY COALESCE(sold.qty_sold, 0) ASC, i.name ASC";


        try (Connection conn = connectionProvider.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
            ps.setDate(3, Date.valueOf(fyStart));
            ps.setDate(4, Date.valueOf(fyEnd));
            ps.setInt(5, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int qtySold = rs.getInt("qty_sold");
                    String category;
                    if (qtySold == 0) {
                        category = "DEAD STOCK";
                    } else if (qtySold <= slowMovingThreshold) {
                        category = "SLOW MOVING";
                    } else {
                        continue; // Skip normal items
                    }
                    items.add(new StockMovementItem(
                            rs.getInt("item_id"), rs.getString("item_name"), rs.getString("barcode"),
                            rs.getInt("current_stock"),
                            JdbcUtil.safeGetBigDecimal(rs, "stock_value"),
                            qtySold, category));
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to generate dead/slow-moving stock report", e);
        }
        return items;
    }

    // ========== GAP 9: Physical Stock Audit — Variance Data ==========

    public record StockAuditItem(int batchId, int itemId, String itemName, String batchNo,
                                  LocalDate expiryDate, int systemQuantity, BigDecimal purchaseRate, BigDecimal mrp) {}

    /**
     * Returns all active batches with stock > 0 for physical stock audit.
     * The user enters physical count externally; variance = physical - system.
     */
    public List<StockAuditItem> getStockAuditSheet() {
        int tenantId = tenantIdSupplier.getAsInt();
        List<StockAuditItem> items = new ArrayList<>();

        String sql = "SELECT ib.id AS batch_id, ib.item_id, i.name AS item_name, ib.batch_no, " +
                "ib.expiry_date, ib.quantity, ib.purchase_rate, ib.mrp " +
                "FROM item_batch ib " +
                "JOIN item i ON ib.item_id = i.id " +
                "WHERE ib.tenant_id = ? AND ib.quantity > 0 AND i.is_active = true " +
                "ORDER BY i.name, ib.batch_no";

        try (Connection conn = connectionProvider.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(new StockAuditItem(
                            rs.getInt("batch_id"), rs.getInt("item_id"),
                            rs.getString("item_name"), rs.getString("batch_no"),
                            rs.getDate("expiry_date") != null ? rs.getDate("expiry_date").toLocalDate() : null,
                            rs.getInt("quantity"),
                            JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"),
                            JdbcUtil.safeGetBigDecimal(rs, "mrp")));
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to generate stock audit sheet", e);
        }
        return items;
    }

    // ========== GAP 10: Opening Stock Entry ==========

    public record OpeningStockEntry(int itemId, String itemName, String batchNo,
                                     LocalDate expiryDate, int quantity,
                                     BigDecimal purchaseRate, BigDecimal mrp) {}

    /**
     * Imports opening stock entries for a new financial year or first-time setup.
     * Creates item_batch records for each entry. Purely for inventory setup.
     */
    public int importOpeningStock(List<OpeningStockEntry> entries, String financialYearLabel) {
        int tenantId = tenantIdSupplier.getAsInt();
        int imported = 0;

        String sqlBatch = "INSERT INTO item_batch (item_id, batch_no, expiry_date, quantity, purchase_rate, mrp, vendor_id, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, NULL, ?)";
        String sqlItem = "UPDATE item SET current_stock = current_stock + ? WHERE id = ? AND tenant_id = ?";

        try (Connection conn = connectionProvider.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement psBatch = conn.prepareStatement(sqlBatch);
                 PreparedStatement psItem = conn.prepareStatement(sqlItem)) {

                for (OpeningStockEntry entry : entries) {
                    if (entry.quantity() <= 0) continue;

                    // Insert batch
                    psBatch.setInt(1, entry.itemId());
                    psBatch.setString(2, entry.batchNo() != null ? entry.batchNo() : "OPENING-" + financialYearLabel);
                    if (entry.expiryDate() != null) {
                        psBatch.setDate(3, Date.valueOf(entry.expiryDate()));
                    } else {
                        psBatch.setNull(3, java.sql.Types.DATE);
                    }
                    psBatch.setInt(4, entry.quantity());
                    psBatch.setBigDecimal(5, entry.purchaseRate());
                    psBatch.setBigDecimal(6, entry.mrp());
                    psBatch.setInt(7, tenantId);
                    psBatch.addBatch();

                    // Update master stock
                    psItem.setInt(1, entry.quantity());
                    psItem.setInt(2, entry.itemId());
                    psItem.setInt(3, tenantId);
                    psItem.addBatch();

                    imported++;
                }

                psBatch.executeBatch();
                psItem.executeBatch();

                // Audit log
                new AuditDAO().log(conn, "item", 0, "OPENING_STOCK",
                        "Opening stock entry: " + imported + " batches imported for " + financialYearLabel);

                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                logger.error("Error importing opening stock", e);
                throw new IllegalStateException("Failed to import opening stock.", e);
            }
        } catch (SQLException e) {
            logger.error("DB connection error for opening stock import", e);
            throw new IllegalStateException("Database error.", e);
        }
        return imported;
    }
}
