package com.saitech.pos.dao;

import com.saitech.pos.model.User;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.List;
import java.util.ArrayList;

public class YearEndDAO {
    private static final Logger logger = LoggerFactory.getLogger(YearEndDAO.class);

    public record PreFlightResult(
            int unclosedShifts, int heldSales, int activeAdvanceOrders,
            int unfiledGstMonths, int negativeStockItems, boolean alreadyClosed) {
        public boolean hasBlockingIssues() {
            return unclosedShifts > 0 || heldSales > 0 || negativeStockItems > 0 || alreadyClosed;
        }
        public boolean hasWarnings() {
            return activeAdvanceOrders > 0 || unfiledGstMonths > 0;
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
            int unfiledGst = queryInt(conn,
                "SELECT COUNT(*) FROM gst_filing_period WHERE tenant_id=? AND financial_year=? AND gstr1_status='OPEN'",
                tenantId, buildFinancialYearLabel(fyEnd));
            int negStock = queryInt(conn,
                "SELECT COUNT(*) FROM item_batch WHERE tenant_id=? AND quantity<0",
                tenantId);
            boolean closed = queryInt(conn,
                "SELECT COUNT(*) FROM financial_year_closure WHERE tenant_id=? AND fy_end_date=?",
                tenantId, java.sql.Date.valueOf(fyEnd)) > 0;
            return new PreFlightResult(unclosed, held, advOrders, unfiledGst, negStock, closed);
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
                
                // 1. Insert header
                int closureId = insertClosure(conn, fyStart, fyEnd, financialYearLabel, tenantId);

                // 2. Snapshots
                snapshotBatchInventory(conn, closureId, tenantId);
                snapshotBalances(conn, closureId, tenantId);
                snapshotGstDigest(conn, closureId, fyStart, fyEnd, tenantId);

                // 3. Accounting Carry-Forward
                carryForwardCustomerBalances(conn, tenantId);
                carryForwardVendorBalances(conn, tenantId);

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
        String sqlBatch = "INSERT INTO financial_year_closure_batch " +
                "(closure_id, item_id, batch_id, batch_no, expiry_date, quantity, purchase_rate, mrp, cost_value, vendor_id, tenant_id) " +
                "SELECT ?, ib.item_id, ib.id, ib.batch_no, ib.expiry_date, ib.quantity, ib.purchase_rate, ib.mrp, " +
                "ROUND(ib.quantity * ib.purchase_rate, 2), ib.vendor_id, ib.tenant_id " +
                "FROM item_batch ib WHERE ib.tenant_id = ? AND ib.quantity > 0";
        try (PreparedStatement ps = conn.prepareStatement(sqlBatch)) {
            ps.setInt(1, closureId);
            ps.setInt(2, tenantId);
            ps.executeUpdate();
        }

        // Maintain backward compatibility with item table snapshot
        String sqlItem = "INSERT INTO financial_year_closure_item " +
                "(closure_id, item_id, item_name, barcode, quantity, purchase_rate, selling_rate, mrp, cost_value, mrp_value, tenant_id) " +
                "SELECT ?, i.id, i.name, i.barcode, SUM(ib.quantity), AVG(ib.purchase_rate), i.selling_rate, i.mrp, " +
                "SUM(ROUND(ib.quantity * ib.purchase_rate, 2)), SUM(ROUND(ib.quantity * i.mrp, 2)), ? " +
                "FROM item i JOIN item_batch ib ON i.id = ib.item_id " +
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
                "COALESCE(SUM(i.cost_value), 0) AS total_cost_value, COALESCE(SUM(i.mrp_value), 0) AS total_mrp_value " +
                "FROM financial_year_closure h LEFT JOIN financial_year_closure_item i ON h.id = i.closure_id " +
                "WHERE h.id = ? GROUP BY h.id, h.status, h.fy_end_date";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, closureId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new YearEndResult(closureId, financialYearLabel, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO, "OPEN", LocalDate.now());
                }

                return new YearEndResult(
                        closureId,
                        financialYearLabel,
                        JdbcUtil.safeGetInt(rs, "item_count"),
                        JdbcUtil.safeGetInt(rs, "total_quantity"),
                        JdbcUtil.safeGetBigDecimal(rs, "total_cost_value"),
                        JdbcUtil.safeGetBigDecimal(rs, "total_mrp_value"),
                        rs.getString("status"),
                        rs.getDate("fy_end_date").toLocalDate());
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
        String sql = "INSERT INTO financial_year_closure_gst (closure_id, total_sales_taxable, total_sales_cgst, total_sales_sgst, total_sales_igst, total_sales_net, tenant_id) " +
                "SELECT ?, SUM(taxable_amount), SUM(cgst_amount), SUM(sgst_amount), SUM(igst_amount), SUM(total_amount), ? " +
                "FROM sales_invoice WHERE tenant_id = ? AND invoice_date >= ? AND invoice_date <= ? AND (status IS NULL OR status != 'CANCELLED')";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, closureId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            ps.setDate(4, Date.valueOf(start));
            ps.setDate(5, Date.valueOf(end));
            ps.executeUpdate();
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
        String sql = "UPDATE gst_filing_period SET snapshot_locked = TRUE WHERE tenant_id = ? AND financial_year = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setString(2, financialYear);
            ps.executeUpdate();
        }
    }

    private void preSeedInvoiceCounters(Connection conn, LocalDate nextDate, int tenantId) throws SQLException {
        String nextFy = buildFinancialYearLabel(nextDate);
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
                String sqlGst = "UPDATE gst_filing_period SET snapshot_locked = FALSE WHERE tenant_id = ? AND financial_year = ?";
                try (PreparedStatement ps = conn.prepareStatement(sqlGst)) {
                    ps.setInt(1, tenantId);
                    ps.setString(2, fyLabel);
                    ps.executeUpdate();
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
        String sql = "SELECT id, financial_year_label, item_count, total_quantity, total_cost_value, total_mrp_value, status, fy_end_date " +
                "FROM financial_year_closure WHERE tenant_id = ? ORDER BY fy_end_date DESC";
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
                            rs.getDate("fy_end_date").toLocalDate()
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
            LocalDate fyEndDate) {
    }

    @FunctionalInterface
    interface ConnectionProvider {
        Connection getConnection() throws SQLException;
    }
}
