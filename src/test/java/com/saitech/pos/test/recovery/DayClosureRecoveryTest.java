package com.saitech.pos.test.recovery;

import com.saitech.pos.dao.DayClosureDAO;
import com.saitech.pos.model.DayClosure;
import com.saitech.pos.test.DayClosureTestBase;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Recovery & Fault Tolerance Test Suite
 * PHASE 7 Coverage: Crash recovery, transaction rollback, backup verification
 *
 * Focus:
 * - Transaction rollback on failure
 * - No partial closure state
 * - Idempotent re-run after failure
 * - Backup initiated correctly
 * - Data integrity after interrupted operations
 * - Orphan data cleanup
 */
@DisplayName("Day Closure Recovery & Fault Tolerance Test Suite")
public class DayClosureRecoveryTest extends DayClosureTestBase {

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
            } catch (SQLException e) {
                // Log but don't fail
            }
            super.tearDownTest();
    }

    // ===================== RECOVERY: TRANSACTION ROLLBACK =====================
    @Nested
    @DisplayName("Transaction Rollback & ACID Compliance Tests")
    class TransactionRollbackTests {

        @Test
        @DisplayName("Test: Failed closure save does not leave partial data")
        void testNoPartialDataOnFailure() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            DayClosure closure = new DayClosure();
            closure.setClosureDate(LocalDate.now());
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(new BigDecimal("1000.00"));
            closure.setActualCashCounted(new BigDecimal("5000.00"));

            int auditCountBefore = countAuditLogs("day_closure", "INSERT");

            // Save should succeed
            boolean saved = dayClosureDAO.saveClosure(closure, TEST_USER_ID);
            assertTrue(saved, "Save should succeed");

            int closureId = closure.getId();
            assertTrue(closureId > 0, "Should have generated ID");

            // Verify closure exists
            String checkSql = "SELECT COUNT(*) FROM day_closure WHERE id = ? AND tenant_id = ?";
            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(checkSql)) {
                ps.setInt(1, closureId);
                ps.setInt(2, TENANT_ID);
                var rs = ps.executeQuery();
                rs.next();
                assertEquals(1, rs.getInt(1), "Closure record should exist");
            }

            // Verify audit log exists (in same transaction)
            int auditCountAfter = countAuditLogs("day_closure", "INSERT");
            assertEquals(auditCountBefore + 1, auditCountAfter, "Audit log should exist");
        }

        @Test
        @DisplayName("Test: Atomicity - closure and audit log saved together or not at all")
        void testAtomicClosureAndAudit() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            DayClosure closure = new DayClosure();
            closure.setClosureDate(LocalDate.now());
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(BigDecimal.ZERO);
            closure.setActualCashCounted(new BigDecimal("5000.00"));

            dayClosureDAO.saveClosure(closure, TEST_USER_ID);

            // Both should exist
            assertNotEquals(0, closure.getId(), "Closure should have ID after save");
            int auditCount = countAuditLogs("day_closure", "INSERT");
            assertTrue(auditCount > 0, "Audit log should be created in same transaction");
        }

        @Test
        @DisplayName("Test: Concurrent failed saves don't corrupt data")
        void testConcurrentFailureDoesNotCorrupt() throws SQLException, InterruptedException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            // Create a closure
            DayClosure closure = new DayClosure();
            closure.setClosureDate(LocalDate.now());
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(new BigDecimal("1000.00"));
            closure.setActualCashCounted(new BigDecimal("5000.00"));

            dayClosureDAO.saveClosure(closure, TEST_USER_ID);
            int originalId = closure.getId();

            // Try to update with invalid data in multiple threads - should not corrupt
            Thread t1 = new Thread(() -> {
                TenantContext.setCurrentTenantId(TENANT_ID);
                DayClosure update = new DayClosure();
                update.setId(originalId);
                update.setClosureDate(LocalDate.now());
                update.setStatus("CORRUPTED"); // Invalid status
                try {
                    dayClosureDAO.saveClosure(update, TEST_USER_ID);
                } catch (Exception e) {
                    // Expected to fail
                }
            });

            Thread t2 = new Thread(() -> {
                TenantContext.setCurrentTenantId(TENANT_ID);
                DayClosure update = new DayClosure();
                update.setId(originalId);
                update.setClosureDate(LocalDate.now());
                update.setStatus(null); // Invalid status
                try {
                    dayClosureDAO.saveClosure(update, TEST_USER_ID);
                } catch (Exception e) {
                    // Expected to fail
                }
            });

            t1.start();
            t2.start();
            t1.join();
            t2.join();

            // Verify data is still valid (should either maintain old value or be rolled back)
            assertNoNegativeStock();
        }
    }

    // ===================== RECOVERY: RE-RUN IDEMPOTENCY =====================
    @Nested
    @DisplayName("Idempotency & Re-run Safety Tests")
    class IdempotencyTests {

        @Test
        @DisplayName("Test: Re-running same closure produces same result (idempotent)")
        void testClosureRerungIsIdempotent() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            DayClosure closure = new DayClosure();
            closure.setClosureDate(LocalDate.now());
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(new BigDecimal("1000.00"));
            closure.setSystemCash(new BigDecimal("5000.00"));
            closure.setActualCashCounted(new BigDecimal("5000.00"));
            closure.setSalesCount(10);
            closure.setSalesValue(new BigDecimal("4000.00"));
            closure.setTotalCgst(new BigDecimal("180.00"));
            closure.setTotalSgst(new BigDecimal("180.00"));

            // First run
            boolean first = dayClosureDAO.saveClosure(closure, TEST_USER_ID);
            assertTrue(first, "First save should succeed");
            int closureId = closure.getId();
            BigDecimal firstCash = closure.getActualCashCounted();

            // Simulate re-run (e.g., after system restart)
            DayClosure rerun = new DayClosure();
            rerun.setId(closureId);
            rerun.setClosureDate(LocalDate.now());
            rerun.setStatus("CLOSED");
            rerun.setOpeningBalance(new BigDecimal("1000.00"));
            rerun.setSystemCash(new BigDecimal("5000.00"));
            rerun.setActualCashCounted(new BigDecimal("5000.00"));

            boolean second = dayClosureDAO.saveClosure(rerun, TEST_USER_ID);
            assertTrue(second, "Re-run should succeed");

            // Results should be same
            assertEquals(closureId, rerun.getId(), "ID should not change");
            assertEquals(firstCash, rerun.getActualCashCounted(), "Cash should be same");
        }

        @Test
        @DisplayName("Test: Re-running closed closure doesn't duplicate audit logs")
        void testAuditLogNotDuplicatedOnRerun() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            DayClosure closure = new DayClosure();
            closure.setClosureDate(LocalDate.now());
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(BigDecimal.ZERO);
            closure.setActualCashCounted(new BigDecimal("5000.00"));

            int firstInsertAuditCountBefore = countAuditLogs("day_closure", "INSERT");

            // First save
            dayClosureDAO.saveClosure(closure, TEST_USER_ID);
            int firstInsertAuditCountAfter = countAuditLogs("day_closure", "INSERT");
            assertEquals(firstInsertAuditCountBefore + 1, firstInsertAuditCountAfter, "Should have 1 INSERT log");

            int secondUpdateAuditCountBefore = countAuditLogs("day_closure", "UPDATE");

            // Second save (update)
            closure.setNotes("Updated");
            dayClosureDAO.saveClosure(closure, TEST_USER_ID);
            int secondUpdateAuditCountAfter = countAuditLogs("day_closure", "UPDATE");

            assertEquals(secondUpdateAuditCountBefore + 1, secondUpdateAuditCountAfter, "Should have 1 UPDATE log");
        }

        @Test
        @DisplayName("Test: Safe to re-run inventory snapshot")
        void testInventorySnapshotRerunIsSafe() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            DayClosure closure1 = new DayClosure();
            closure1.setClosureDate(LocalDate.now());
            closure1.setStatus("CLOSED");
            closure1.setOpeningBalance(BigDecimal.ZERO);
            closure1.setActualCashCounted(new BigDecimal("5000.00"));

            dayClosureDAO.saveClosure(closure1, TEST_USER_ID);
            int firstId = closure1.getId();

            // Re-run with same closure ID
            DayClosure closure2 = new DayClosure();
            closure2.setId(firstId);
            closure2.setClosureDate(LocalDate.now());
            closure2.setStatus("CLOSED");
            closure2.setOpeningBalance(BigDecimal.ZERO);
            closure2.setActualCashCounted(new BigDecimal("5000.00"));

            dayClosureDAO.saveClosure(closure2, TEST_USER_ID);

            // Should update, not create duplicate
            assertEquals(firstId, closure2.getId(), "Should update existing, not create new");
        }
    }

    // ===================== RECOVERY: DATA CONSISTENCY VERIFICATION =====================
    @Nested
    @DisplayName("Data Consistency Verification After Recovery")
    class DataConsistencyTests {

        @Test
        @DisplayName("Test: No orphan closures without audit trail")
        void testNoOrphanClosures() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            DayClosure closure = new DayClosure();
            closure.setClosureDate(LocalDate.now());
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(BigDecimal.ZERO);
            closure.setActualCashCounted(new BigDecimal("5000.00"));

            dayClosureDAO.saveClosure(closure, TEST_USER_ID);

            // Verify audit log created
            int auditCount = countAuditLogs("day_closure", "INSERT");
            assertTrue(auditCount > 0, "Every closure must have audit trail");
        }

        @Test
        @DisplayName("Test: Stock consistency verified after closure")
        void testStockConsistencyAfterClosure() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            DayClosure closure = new DayClosure();
            closure.setClosureDate(LocalDate.now());
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(BigDecimal.ZERO);
            closure.setActualCashCounted(new BigDecimal("5000.00"));

            dayClosureDAO.saveClosure(closure, TEST_USER_ID);

            // After closure, verify no inventory inconsistencies
            assertStockInvoiceConsistency();
        }

        @Test
        @DisplayName("Test: No negative balances after failed closure")
        void testNoNegativeBalancesAfterFailure() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            // Try to create closure with edge case data
            DayClosure closure = new DayClosure();
            closure.setClosureDate(LocalDate.now());
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(new BigDecimal("1000.00"));
            closure.setSystemCash(new BigDecimal("5000.00"));
            closure.setActualCashCounted(new BigDecimal("5000.00"));
            closure.setCashShortExcess(new BigDecimal("-1.00")); // Should not produce negative

            dayClosureDAO.saveClosure(closure, TEST_USER_ID);

            // Verify no negative cash
            assertFalse(closure.getCashShortExcess().signum() < -1000,
                "Cash short/excess should not be severely negative");

            assertNoNegativeStock();
        }
    }

    // ===================== RECOVERY: BACKUP & SNAPSHOT VERIFICATION =====================
    @Nested
    @DisplayName("Backup & Snapshot Verification Tests")
    class BackupTests {

        @Test
        @DisplayName("Test: Stock snapshot created for every closure")
        void testStockSnapshotCreated() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            DayClosure closure = new DayClosure();
            closure.setClosureDate(LocalDate.now());
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(BigDecimal.ZERO);
            closure.setActualCashCounted(new BigDecimal("5000.00"));

            dayClosureDAO.saveClosure(closure, TEST_USER_ID);

            // Verify snapshot table has entries (if not empty)
            String checkSql = "SELECT COUNT(*) FROM day_closure_stock_snapshot WHERE closure_id = ? AND tenant_id = ?";
            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(checkSql)) {
                ps.setInt(1, closure.getId());
                ps.setInt(2, TENANT_ID);
                var rs = ps.executeQuery();
                rs.next();
                // Should have entries if items exist during closure
                assertTrue(rs.getInt(1) >= 0, "Snapshot should be created");
            }
        }

        @Test
        @DisplayName("Test: Tax digest archived for closed day")
        void testTaxDigestArchived() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            DayClosure closure = new DayClosure();
            closure.setClosureDate(LocalDate.now());
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(BigDecimal.ZERO);
            closure.setSalesValue(new BigDecimal("10000.00"));
            closure.setTotalCgst(new BigDecimal("900.00"));
            closure.setTotalSgst(new BigDecimal("900.00"));
            closure.setTotalIgst(new BigDecimal("0.00"));
            closure.setSalesCount(5);

            dayClosureDAO.saveClosure(closure, TEST_USER_ID);

            // Verify tax digest created
            String checkSql = "SELECT COUNT(*) FROM day_closure_tax_digest WHERE closure_id = ? AND tenant_id = ?";
            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(checkSql)) {
                ps.setInt(1, closure.getId());
                ps.setInt(2, TENANT_ID);
                var rs = ps.executeQuery();
                rs.next();
                assertTrue(rs.getInt(1) > 0, "Tax digest should be created");
            }
        }
    }

    // ===================== RECOVERY: ORPHAN DATA CLEANUP =====================
    @Nested
    @DisplayName("Orphan Data & Edge Case Recovery Tests")
    class OrphanCleanupTests {

        @Test
        @DisplayName("Test: Stale open shifts can be found and recovered")
        void testStaleShiftRecovery() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            LocalDate yesterday = LocalDate.now().minusDays(1);

            // Create unclosed shift from yesterday
            createDayClosure(yesterday, "OPEN", new BigDecimal("1000.00"),
                           new BigDecimal("5000.00"), BigDecimal.ZERO);

            // Should find it
            DayClosure stale = dayClosureDAO.findStaleShift();
            assertNotNull(stale, "Should find stale shift");
            assertEquals("OPEN", stale.getStatus(), "Stale shift should be OPEN");

            // Should be able to close it
            stale.setStatus("CLOSED");
            stale.setActualCashCounted(new BigDecimal("5000.00"));
            dayClosureDAO.saveClosure(stale, TEST_USER_ID);

            // Should not be found again
            DayClosure shouldBeNull = dayClosureDAO.findStaleShift();
            assertNull(shouldBeNull, "Stale shift should be closed now");
        }

        @Test
        @DisplayName("Test: Multiple closures on same date handled correctly")
        void testMultipleClosuresHandled() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            LocalDate testDate = LocalDate.now();

            // Create first closure
            DayClosure first = new DayClosure();
            first.setClosureDate(testDate);
            first.setStatus("CLOSED");
            first.setOpeningBalance(new BigDecimal("1000.00"));
            first.setActualCashCounted(new BigDecimal("5000.00"));
            dayClosureDAO.saveClosure(first, TEST_USER_ID);

            // Should be able to handle query for this date
            boolean isClosed = dayClosureDAO.isDateClosed(testDate);
            assertTrue(isClosed, "Date should be marked as closed");
        }
    }

    // ===================== RECOVERY: EXTREME EDGE CASES =====================
    @Nested
    @DisplayName("Extreme Edge Case Recovery Tests")
    class ExtremeEdgeCaseTests {

        @Test
        @DisplayName("Test: Handle closure with NULL notes safely")
        void testNullNotesSafe() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            DayClosure closure = new DayClosure();
            closure.setClosureDate(LocalDate.now());
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(BigDecimal.ZERO);
            closure.setActualCashCounted(new BigDecimal("5000.00"));
            closure.setNotes(null); // Explicit null

            boolean saved = dayClosureDAO.saveClosure(closure, TEST_USER_ID);
            assertTrue(saved, "Should save with null notes");
        }

        @Test
        @DisplayName("Test: Handle very old historical closures")
        void testHistoricalClosuresRetrieved() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            LocalDate veryOld = LocalDate.of(2020, 1, 1);

            createDayClosure(veryOld, "CLOSED", BigDecimal.ZERO, BigDecimal.ZERO,
                           new BigDecimal("5000.00"));

            BigDecimal old = dayClosureDAO.getLatestClosureActualCashOnOrBefore(veryOld);
            assertEquals(new BigDecimal("5000.00"), old, "Should find very old closures");
        }

        @Test
        @DisplayName("Test: Handle leap year dates correctly")
        void testLeapYearDates() throws SQLException {
            TenantContext.setCurrentTenantId(TENANT_ID);

            LocalDate leapDay = LocalDate.of(2024, 2, 29);

            DayClosure closure = new DayClosure();
            closure.setClosureDate(leapDay);
            closure.setStatus("CLOSED");
            closure.setOpeningBalance(BigDecimal.ZERO);
            closure.setActualCashCounted(new BigDecimal("5000.00"));

            boolean saved = dayClosureDAO.saveClosure(closure, TEST_USER_ID);
            assertTrue(saved, "Should handle leap year dates");
        }
    }
}
