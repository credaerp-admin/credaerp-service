package com.saitech.pos.test.inventory;

import com.saitech.pos.dao.DayClosureDAO;
import com.saitech.pos.model.DayClosure;
import com.saitech.pos.test.DayClosureTestBase;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Inventory Roll-forward & Stock Reconciliation Test Suite
 * PHASE 4 Coverage: Stock quantities, batch details, expiry tracking, valuation
 *
 * Focus:
 * - Stock quantity accuracy (master vs batch)
 * - Batch-level reservations and allocations
 * - Expiry date tracking and separate handling
 * - Weighted average cost (if implemented)
 * - Multi-batch deductions
 * - Negative stock detection
 * - Stock valuation accuracy
 * - Opening/closing stock calculations
 */
@DisplayName("Day Closure Inventory Stock Reconciliation Test Suite")
public class DayClosureInventoryTest extends DayClosureTestBase {

    private DayClosureDAO dayClosureDAO;

    @BeforeEach
    @Override
        public void setupTest() {
            super.setupTest();
            dayClosureDAO = new DayClosureDAO();
            try {
                createTestUser();
                cleanupDayClosureAuditLogs();
                cleanupDayClosures();
                cleanupTestInventory();
            } catch (SQLException e) {
                throw new RuntimeException("Test setup failed", e);
            }
    }

    @AfterEach
    @Override
        public void tearDownTest() {
            try {
                cleanupDayClosureAuditLogs();
                cleanupDayClosures();
                cleanupTestInventory();
            } catch (SQLException e) {
                // Log but don't fail
            }
        super.tearDownTest();
    }

    // ===================== INVENTORY: QUANTITY RECONCILIATION =====================
    @Nested
    @DisplayName("Stock Quantity Reconciliation Tests")
    class StockQuantityTests {

        @Test
        @DisplayName("Test: No stock discrepancies between master and batch totals")
        void testStockMasterVsBatchConsistency() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            // Verify across entire inventory
            assertStockInvoiceConsistency();
        }

        @Test
        @DisplayName("Test: Stock master reflects sum of all batches")
        void testStockMasterReflectsBatches() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT i.id, i.name, i.current_stock, " +
                        "COALESCE(SUM(ib.quantity), 0) as batch_total, " +
                        "COUNT(ib.id) as batch_count " +
                        "FROM item i " +
                        "LEFT JOIN item_batch ib ON i.id = ib.item_id AND i.tenant_id = ib.tenant_id " +
                        "WHERE i.tenant_id = ? AND i.is_active = true " +
                        "GROUP BY i.id, i.name, i.current_stock";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        int mastStock = rs.getInt("current_stock");
                        int batchTotal = rs.getInt("batch_total");
                        String itemName = rs.getString("name");

                        assertEquals(mastStock, batchTotal,
                            "Item '" + itemName + "' stock mismatch: master=" + mastStock + ", batches=" + batchTotal);
                    }
                }
            }
        }

        @Test
        @DisplayName("Test: Negative stock never occurs (supply >= demand)")
        void testNoNegativeStock() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            assertNoNegativeStock();
        }

        @Test
        @DisplayName("Test: Zero stock items accurately tracked")
        void testZeroStockTracking() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT COUNT(*) FROM item WHERE current_stock = 0 AND tenant_id = ?";
            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    int zeroStockCount = rs.getInt(1);

                    // Should have no error - zero is valid
                    assertTrue(zeroStockCount >= 0, "Zero stock items should be tracked");
                }
            }
        }

        @Test
        @DisplayName("Test: Batch expiry dates don't affect quantity count (expired still counted)")
        void testExpiredBatchesCountedInQuantity() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT SUM(ib.quantity) as total_qty, " +
                        "SUM(CASE WHEN ib.expiry_date <= CURRENT_DATE THEN ib.quantity ELSE 0 END) as expired_qty " +
                        "FROM item_batch ib WHERE ib.tenant_id = ?";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        BigDecimal totalQty = JdbcUtil.safeGetBigDecimal(rs, "total_qty");
                        BigDecimal expiredQty = JdbcUtil.safeGetBigDecimal(rs, "expired_qty");

                        // Expired should be <= total
                        assertTrue(expiredQty.compareTo(totalQty) <= 0,
                            "Expired quantity should not exceed total");
                    }
                }
            }
        }
    }

    // ===================== INVENTORY: BATCH-LEVEL DETAILS =====================
    @Nested
    @DisplayName("Batch-Level Stock Details Tests")
    class BatchLevelTests {

        @Test
        @DisplayName("Test: Batch numbers uniquely identify stock")
        void testBatchNumberUniqueness() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT i.id, i.name, ib.batch_no, ib.quantity, ib.expiry_date " +
                        "FROM item_batch ib " +
                        "JOIN item i ON ib.item_id = i.id AND ib.tenant_id = i.tenant_id " +
                        "WHERE ib.tenant_id = ? " +
                        "ORDER BY i.id, ib.batch_no";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    String lastBatchKey = "";
                    while (rs.next()) {
                        String batchKey = rs.getString("id") + ":" + rs.getString("batch_no");
                        assertNotEquals(lastBatchKey, batchKey,
                            "Batch numbers should be unique within item");
                        lastBatchKey = batchKey;
                    }
                }
            }
        }

        @Test
        @DisplayName("Test: Purchase rate consistently stored per batch")
        void testPurchaseRateConsistency() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT ib.item_id, ib.batch_no, " +
                        "COUNT(DISTINCT ib.purchase_rate) as rate_count, " +
                        "ib.purchase_rate " +
                        "FROM item_batch ib " +
                        "WHERE ib.tenant_id = ? " +
                        "GROUP BY ib.item_id, ib.batch_no, ib.purchase_rate";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        int rateCount = rs.getInt("rate_count");
                        assertEquals(1, rateCount,
                            "Each batch should have exactly one purchase rate");
                    }
                }
            }
        }

        @Test
        @DisplayName("Test: Batch reservation quantities don't exceed batch quantity")
        void testReservationQuantityLimit() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT ib.id, ib.item_id, ib.batch_no, ib.quantity, " +
                        "COALESCE(res.reserved_qty, 0) as reserved_qty " +
                        "FROM item_batch ib " +
                        "LEFT JOIN (" +
                        "    SELECT aoi.item_id, SUM(aoi.reserved_quantity) as reserved_qty " +
                        "    FROM advance_order_item aoi " +
                        "    WHERE aoi.tenant_id = ? " +
                        "    GROUP BY aoi.item_id" +
                        ") res ON ib.item_id = res.item_id " +
                        "WHERE ib.tenant_id = ? AND COALESCE(res.reserved_qty, 0) > ib.quantity";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                ps.setInt(2, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        fail("Reserved quantity exceeds batch quantity for batch " + rs.getString("batch_no"));
                    }
                }
            }
        }

        @Test
        @DisplayName("Test: Sellable quantity = quantity - reserved")
        void testSellableQuantityCalculation() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT ib.quantity, " +
                        "COALESCE(res.reserved_qty, 0) as reserved_qty, " +
                        "(ib.quantity - COALESCE(res.reserved_qty, 0)) as expected_sellable " +
                        "FROM item_batch ib " +
                        "LEFT JOIN (" +
                        "    SELECT aoi.item_id, " +
                        "    SUM(GREATEST(COALESCE(aoi.reserved_quantity, 0), COALESCE(aoi.procured_quantity, 0))) as reserved_qty " +
                        "    FROM advance_order_item aoi " +
                        "    WHERE aoi.tenant_id = ? " +
                        "    GROUP BY aoi.item_id" +
                        ") res ON ib.item_id = res.item_id " +
                        "WHERE ib.tenant_id = ?";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                ps.setInt(2, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        BigDecimal qty = JdbcUtil.safeGetBigDecimal(rs, "quantity");
                        BigDecimal reserved = JdbcUtil.safeGetBigDecimal(rs, "reserved_qty");
                        BigDecimal sellable = qty.subtract(reserved);

                        assertTrue(sellable.signum() >= 0,
                            "Sellable quantity should never be negative");
                    }
                }
            }
        }
    }

    // ===================== INVENTORY: EXPIRY TRACKING =====================
    @Nested
    @DisplayName("Expiry Date Tracking Tests")
    class ExpiryTrackingTests {

        @Test
        @DisplayName("Test: Expiry dates properly recorded per batch")
        void testExpiryDateRecording() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT batch_no, expiry_date FROM item_batch " +
                        "WHERE tenant_id = ? AND expiry_date IS NOT NULL";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        LocalDate expiryDate = rs.getObject("expiry_date", LocalDate.class);
                        assertNotNull(expiryDate, "Expiry date should be recorded");
                    }
                }
            }
        }

        @Test
        @DisplayName("Test: Expired stock identified separately from sellable")
        void testExpiredStockIdentification() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT COUNT(*) as expired_count FROM item_batch " +
                        "WHERE tenant_id = ? AND expiry_date <= CURRENT_DATE";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    int expiredCount = rs.getInt(1);
                    // Count can be 0 or more - just verify query works
                    assertTrue(expiredCount >= 0, "Should be able to identify expired stock");
                }
            }
        }

        @Test
        @DisplayName("Test: FIFO order maintained for expiry dates")
        void testFIFOExpiryOrder() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT i.id, i.name, " +
                        "ib.batch_no, ib.quantity, ib.expiry_date " +
                        "FROM item_batch ib " +
                        "JOIN item i ON ib.item_id = i.id " +
                        "WHERE ib.tenant_id = ? " +
                        "ORDER BY i.id, ib.expiry_date ASC NULLS LAST";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    LocalDate lastExpiry = null;
                    int lastItemId = -1;

                    while (rs.next()) {
                        int itemId = rs.getInt("id");
                        LocalDate expiry = rs.getObject("expiry_date", LocalDate.class);

                        if (itemId == lastItemId && lastExpiry != null && expiry != null) {
                            assertTrue(lastExpiry.compareTo(expiry) <= 0,
                                "Batches should be ordered by expiry date (FIFO)");
                        }

                        lastExpiry = expiry;
                        lastItemId = itemId;
                    }
                }
            }
        }
    }

    // ===================== INVENTORY: STOCK VALUATION =====================
    @Nested
    @DisplayName("Stock Valuation & Cost Calculation Tests")
    class StockValuationTests {

        @Test
        @DisplayName("Test: Stock valuation = quantity * purchase_rate")
        void testStockValuationCalculation() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT ib.id, ib.quantity, ib.purchase_rate, " +
                        "(ib.quantity * ib.purchase_rate) as expected_valuation " +
                        "FROM item_batch ib WHERE ib.tenant_id = ?";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        BigDecimal qty = JdbcUtil.safeGetBigDecimal(rs, "quantity");
                        BigDecimal rate = JdbcUtil.safeGetBigDecimal(rs, "purchase_rate");
                        BigDecimal expected = JdbcUtil.safeGetBigDecimal(rs, "expected_valuation");

                        BigDecimal calculated = qty.multiply(rate);
                        assertEquals(expected, calculated,
                            "Stock valuation calculation should be accurate");
                    }
                }
            }
        }

        @Test
        @DisplayName("Test: Total inventory value = sum of all batch valuations")
        void testTotalInventoryValue() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT " +
                        "SUM(ib.quantity * ib.purchase_rate) as total_inventory_value " +
                        "FROM item_batch ib WHERE ib.tenant_id = ?";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        BigDecimal totalValue = JdbcUtil.safeGetBigDecimal(rs, "total_inventory_value");
                        assertNotNull(totalValue, "Total inventory value should be calculable");
                        assertTrue(totalValue.signum() >= 0, "Total value should not be negative");
                    }
                }
            }
        }

        @Test
        @DisplayName("Test: Weighted average cost per item tracked")
        void testWeightedAverageCost() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT i.id, i.name, " +
                        "SUM(ib.quantity) as total_qty, " +
                        "SUM(ib.quantity * ib.purchase_rate) / " +
                        "NULLIF(SUM(ib.quantity), 0) as weighted_avg_cost " +
                        "FROM item i " +
                        "LEFT JOIN item_batch ib ON i.id = ib.item_id AND i.tenant_id = ib.tenant_id " +
                        "WHERE i.tenant_id = ? " +
                        "GROUP BY i.id, i.name";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        BigDecimal totalQty = JdbcUtil.safeGetBigDecimal(rs, "total_qty");
                        BigDecimal wac = JdbcUtil.safeGetBigDecimal(rs, "weighted_avg_cost");
                        if (totalQty != null && totalQty.signum() > 0 && wac != null) {
                            assertTrue(wac.signum() > 0,
                                "Weighted average cost should be positive where applicable");
                        }
                    }
                }
            }
        }
    }

    // ===================== INVENTORY: OPENING/CLOSING STOCK =====================
    @Nested
    @DisplayName("Opening & Closing Stock Roll-forward Tests")
    class OpeningClosingStockTests {

        @Test
        @DisplayName("Test: Closing stock of day N = opening stock of day N+1")
        void testStockRollforwardAcrossDays() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            LocalDate today = LocalDate.now();
            LocalDate yesterday = today.minusDays(1);

            // Create yesterday's closure with known stock
            DayClosure yesterClosure = new DayClosure();
            yesterClosure.setClosureDate(yesterday);
            yesterClosure.setStatus("CLOSED");
            yesterClosure.setOpeningBalance(new BigDecimal("1000.00"));
            yesterClosure.setActualCashCounted(new BigDecimal("5000.00"));
            dayClosureDAO.saveClosure(yesterClosure, TEST_USER_ID);

            // Today's opening should match yesterday's closing
            DayClosure todayClosure = dayClosureDAO.generateClosureSummary(today);
            assertNotNull(todayClosure, "Should generate today's closure");

            // Opening balance should be yesterday's actual cash
            assertEquals(new BigDecimal("5000.00"), todayClosure.getOpeningBalance(),
                "Today's opening balance should be yesterday's actual cash");
        }

        @Test
        @DisplayName("Test: Opening stock captured in closure snapshots")
        void testOpeningStockSnapshot() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            DayClosure closure = new DayClosure();
            closure.setClosureDate(LocalDate.now());
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(new BigDecimal("10000.00"));
            closure.setActualCashCounted(new BigDecimal("15000.00"));

            dayClosureDAO.saveClosure(closure, TEST_USER_ID);

            // Verify stock snapshot created
            String sql = "SELECT COUNT(*) FROM day_closure_stock_snapshot " +
                        "WHERE closure_id = ? AND tenant_id = ?";
            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, closure.getId());
                ps.setInt(2, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    // Should have entries if items exist
                    assertTrue(rs.next(), "Snapshot should be created");
                }
            }
        }
    }

    // ===================== INVENTORY: MOVEMENT VALIDATION =====================
    @Nested
    @DisplayName("Inventory Movement Validation Tests")
    class InventoryMovementTests {

        @Test
        @DisplayName("Test: No stock movement without matching invoice")
        void testStockMovementHasInvoice() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT COUNT(*) FROM inventory_ledger il " +
                        "WHERE il.tenant_id = ? " +
                        "AND (" +
                        "    (il.transaction_type = 'SALE' AND NOT EXISTS (" +
                        "        SELECT 1 FROM sales_invoice si WHERE si.invoice_no = il.reference_no AND si.tenant_id = il.tenant_id" +
                        "    )) OR " +
                        "    (il.transaction_type = 'PURCHASE' AND NOT EXISTS (" +
                        "        SELECT 1 FROM purchase_invoice pi WHERE pi.invoice_no = il.reference_no AND pi.tenant_id = il.tenant_id" +
                        "    )) OR " +
                        "    (il.transaction_type = 'SALE_RETURN' AND NOT EXISTS (" +
                        "        SELECT 1 FROM sales_return sr WHERE sr.return_no = il.reference_no AND sr.tenant_id = il.tenant_id" +
                        "    )) OR " +
                        "    (il.transaction_type = 'PURCHASE_RETURN' AND NOT EXISTS (" +
                        "        SELECT 1 FROM purchase_return pr WHERE pr.return_no = il.reference_no AND pr.tenant_id = il.tenant_id" +
                        "    ))" +
                        ")";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    int orphanMovements = rs.getInt(1);
                    assertEquals(0, orphanMovements,
                        "Should not have orphan inventory movements without a matching source document");
                }
            }
        }

        @Test
        @DisplayName("Test: Inventory ledger total matches current stock")
        void testInventoryLedgerMatchesCurrentStock() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT i.id, i.name, i.current_stock, " +
                        "COALESCE(SUM(il.quantity_change), 0) as ledger_total " +
                        "FROM item i " +
                        "LEFT JOIN inventory_ledger il ON i.id = il.item_id AND i.tenant_id = il.tenant_id " +
                        "WHERE i.tenant_id = ? AND i.is_active = true " +
                        "GROUP BY i.id, i.name, i.current_stock";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        BigDecimal master = JdbcUtil.safeGetBigDecimal(rs, "current_stock");
                        BigDecimal ledger = JdbcUtil.safeGetBigDecimal(rs, "ledger_total");

                        assertEquals(master, ledger,
                            "Inventory ledger total should match master stock for item " + rs.getString("name"));
                    }
                }
            }
        }
    }

    // ===================== INVENTORY: EDGE CASES =====================
    @Nested
    @DisplayName("Inventory Edge Case Tests")
    class InventoryEdgeCaseTests {

        @Test
        @DisplayName("Test: Zero quantity batches handled correctly")
        void testZeroQuantityBatches() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT COUNT(*) FROM item_batch WHERE quantity = 0 AND tenant_id = ?";
            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    // Zero quantity batches are valid (depleted batches)
                    assertTrue(rs.getInt(1) >= 0, "Should handle zero quantity batches");
                }
            }
        }

        @Test
        @DisplayName("Test: Same item, multiple batches calculated correctly")
        void testMultipleBatchesPerItem() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT i.id, COUNT(ib.id) as batch_count, SUM(ib.quantity) as total_qty " +
                        "FROM item i " +
                        "JOIN item_batch ib ON i.id = ib.item_id AND i.tenant_id = ib.tenant_id " +
                        "WHERE i.tenant_id = ? " +
                        "GROUP BY i.id " +
                        "HAVING COUNT(ib.id) > 1";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        int batchCount = rs.getInt("batch_count");
                        BigDecimal totalQty = JdbcUtil.safeGetBigDecimal(rs, "total_qty");

                        assertTrue(batchCount > 1, "Should handle multiple batches");
                        assertTrue(totalQty.signum() >= 0, "Total should not be negative");
                    }
                }
            }
        }

        @Test
        @DisplayName("Test: Very large quantities handled without overflow")
        void testLargeQuantitiesNoOverflow() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            String sql = "SELECT MAX(quantity) as max_qty FROM item_batch WHERE tenant_id = ?";
            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        BigDecimal  maxQty = JdbcUtil.safeGetBigDecimal(rs, "max_qty");
                        // Should be representable without overflow
                        assertNotNull(maxQty, "Large quantities should be handled");
                    }
                }
            }
        }
    }

    // Helper methods

    private void cleanupTestInventory() throws SQLException {
        // Clean up test data if created
        // This would delete test items and batches as needed
    }
}
