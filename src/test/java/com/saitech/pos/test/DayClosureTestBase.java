package com.saitech.pos.test;

import com.saitech.pos.model.User;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;

import com.saitech.pos.util.DatabaseInitializer;

/**
 * Base test class providing shared test infrastructure for Day Closure suite.
 * Manages database setup, teardown, and assertion helpers.
 */
public class DayClosureTestBase extends TestContainerDatabaseBase {
    protected static final int TENANT_ID = 1;
    protected static final int TEST_USER_ID = 1;
    protected static final String TEST_USERNAME = "TEST_USER";

    @BeforeEach
    protected void setupTest() {
        TenantContext.setCurrentTenantId(TENANT_ID);
        try {
            cleanupDatabase();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to clean up test database", e);
        }
    }

    protected void cleanupDatabase() throws SQLException {
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try (java.sql.Statement stmt = conn.createStatement()) {
                stmt.execute("TRUNCATE TABLE app_user, sales_invoice_payment, sales_item, sales_invoice, " +
                             "purchase_item, purchase_invoice, " +
                             "sales_return_item, sales_return, " +
                             "purchase_return_item, purchase_return, " +
                             "inventory_ledger, item_batch, item, customer, " +
                             "gl_voucher_line, gl_voucher, " +
                             "day_closure_stock_snapshot, day_closure_tax_digest, day_closure RESTART IDENTITY CASCADE");
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    @AfterEach
    protected void tearDownTest() {
        TenantContext.clear();
    }

    /**
     * Creates a test user for audit trails
     */
    protected void createTestUser() throws SQLException {
        String sql = "INSERT INTO app_user (id, username, password_hash, full_name, role_id, is_active, tenant_id) VALUES (?, ?, ?, ?, ?, ?, ?) " +
                     "ON CONFLICT (id) DO NOTHING";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TEST_USER_ID);
            ps.setString(2, TEST_USERNAME);
            ps.setString(3, "hashed_password");
            ps.setString(4, TEST_USERNAME);
            ps.setInt(5, 1);
            ps.setBoolean(6, true);
            ps.setInt(7, TENANT_ID);
            ps.executeUpdate();
        }

        User user = new User();
        user.setId(TEST_USER_ID);
        user.setUsername(TEST_USERNAME);
        user.setFullName(TEST_USERNAME);
        user.setActive(true);
        user.setTenantId(TENANT_ID);
        SessionManager.setCurrentUser(user);
    }

    /**
     * Creates a day closure record for testing
     */
    protected int createDayClosure(LocalDate date, String status, BigDecimal openingBalance,
                                   BigDecimal systemCash, BigDecimal actualCash) throws SQLException {
        String sql = "INSERT INTO day_closure " +
                     "(closure_date, status, opened_at, closed_by, opening_balance, system_cash, actual_cash_counted, tenant_id) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, java.sql.Date.valueOf(date));
            ps.setString(2, status);
            ps.setTimestamp(3, java.sql.Timestamp.valueOf(date.atStartOfDay()));
            ps.setInt(4, TEST_USER_ID);
            ps.setBigDecimal(5, openingBalance);
            ps.setBigDecimal(6, systemCash);
            ps.setBigDecimal(7, actualCash);
            ps.setInt(8, TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        return -1;
    }

    /**
     * Cleans up test data from day_closure
     */
    protected void cleanupDayClosures() throws SQLException {
        String deleteStockSnapshots = "DELETE FROM day_closure_stock_snapshot " +
                                      "WHERE closure_id IN (SELECT id FROM day_closure WHERE tenant_id = ?)";
        String deleteTaxDigests = "DELETE FROM day_closure_tax_digest " +
                                  "WHERE closure_id IN (SELECT id FROM day_closure WHERE tenant_id = ?)";
        String deleteClosures = "DELETE FROM day_closure WHERE tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement psStock = conn.prepareStatement(deleteStockSnapshots);
             PreparedStatement psTax = conn.prepareStatement(deleteTaxDigests);
             PreparedStatement psClosure = conn.prepareStatement(deleteClosures)) {
            psStock.setInt(1, TENANT_ID);
            psStock.executeUpdate();

            psTax.setInt(1, TENANT_ID);
            psTax.executeUpdate();

            psClosure.setInt(1, TENANT_ID);
            psClosure.executeUpdate();
        }
    }

    /**
     * No-op: audit_log is strictly append-only (V46 migration, trg_append_only_audit_log trigger
     * backed by fn_prevent_all_mutation). Any DELETE raises TAMPER_DETECTION_VIOLATION.
     * Tests must tolerate accumulating audit rows; use countAuditLogs() for assertions
     * rather than relying on a clean-slate audit table.
     */
    protected void cleanupDayClosureAuditLogs() throws SQLException {
        // Intentionally left empty — audit_log rows cannot be deleted by design.
    }

    /**
     * Assertion helper: Verify financial balance integrity
     */
    protected void assertFinancialBalanceConsistency(BigDecimal openingBalance, BigDecimal systemTotal, BigDecimal actualCounted) {
        // In a properly reconciled closure, accountings should match
        BigDecimal expectedTotal = openingBalance.add(systemTotal);
        // Allow for small rounding differences (paise level)
        boolean consistent = Math.abs(expectedTotal.subtract(actualCounted).doubleValue()) < 0.01;
        if (!consistent) {
            throw new AssertionError(String.format(
                "Financial inconsistency detected: Opening=%s, SystemTotal=%s, Actual=%s, Expected=%s",
                openingBalance, systemTotal, actualCounted, expectedTotal
            ));
        }
    }

    /**
     * Assertion helper: Verify no negative stock
     */
    protected void assertNoNegativeStock() throws SQLException {
        String sql = "SELECT COUNT(*) FROM item WHERE current_stock < 0 AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) {
                    throw new AssertionError("Found items with negative stock after closure!");
                }
            }
        }
    }

    /**
     * Assertion helper: Verify GST totals match
     */
    protected void assertGSTConsistency(BigDecimal saleCgst, BigDecimal saleSgst, BigDecimal saleIgst,
                                        BigDecimal returnCgst, BigDecimal returnSgst, BigDecimal returnIgst) {
        BigDecimal netCgst = saleCgst.subtract(returnCgst);
        BigDecimal netSgst = saleSgst.subtract(returnSgst);
        BigDecimal netIgst = saleIgst.subtract(returnIgst);

        if (netCgst.signum() < 0 || netSgst.signum() < 0 || netIgst.signum() < 0) {
            throw new AssertionError(String.format(
                "GST negative after returns: CGST=%s, SGST=%s, IGST=%s",
                netCgst, netSgst, netIgst
            ));
        }
    }

    /**
     * Assertion helper: Verify inventory totals match invoice totals
     */
    protected void assertStockInvoiceConsistency() throws SQLException {
        String checkSql =
            "SELECT i.id, i.name, i.current_stock, " +
            "COALESCE(SUM(ib.quantity), 0) as batch_total " +
            "FROM item i " +
            "LEFT JOIN item_batch ib ON i.id = ib.item_id AND i.tenant_id = ib.tenant_id " +
            "WHERE i.tenant_id = ? " +
            "GROUP BY i.id, i.name, i.current_stock " +
            "HAVING i.current_stock <> COALESCE(SUM(ib.quantity), 0)";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(checkSql)) {
            ps.setInt(1, TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    throw new AssertionError(String.format(
                        "Stock inconsistency: Item %s (ID:%d) has %d in master but different in batches",
                        rs.getString("name"), rs.getInt("id"), rs.getInt("current_stock")
                    ));
                }
            }
        }
    }

    /**
     * Assertion helper: Count audit logs for an operation
     */
    protected int countAuditLogs(String tableName, String action) throws SQLException {
        String sql = "SELECT COUNT(*) FROM audit_log WHERE table_name = ? AND action = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tableName);
            ps.setString(2, action);
            ps.setInt(3, TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        return 0;
    }

    /**
     * Fetches the last closed day's actual cash for opening balance tests
     */
    protected BigDecimal getLatestClosedDayActualCash() throws SQLException {
        String sql = "SELECT actual_cash_counted FROM day_closure " +
                     "WHERE status = 'CLOSED' AND tenant_id = ? " +
                     "ORDER BY closure_date DESC, id DESC LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getBigDecimal("actual_cash_counted");
                }
            }
        }
        return BigDecimal.ZERO;
    }
}
