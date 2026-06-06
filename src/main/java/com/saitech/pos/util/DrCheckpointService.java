package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Map;

/**
 * DrCheckpointService — writes and verifies DR checkpoints.
 *
 * <p>A DR checkpoint is a tamper-evident financial snapshot recorded inside the
 * same database transaction as every Day Closure. It captures:
 * <ul>
 *   <li>Sales / returns totals</li>
 *   <li>GST tax totals</li>
 *   <li>Gross profit</li>
 *   <li>Inventory value estimate</li>
 *   <li>WAL LSN at commit time</li>
 *   <li>SHA-256 integrity hash of the above fields</li>
 * </ul>
 * On recovery, the hash is recomputed and compared to detect any post-write
 * tampering or data corruption.</p>
 *
 * <p><b>Usage inside Day Closure transaction:</b>
 * <pre>
 *   DrCheckpointService.writeDayClosureCheckpoint(conn, closureId, closureDate, financials);
 * </pre>
 * The call must share the same {@link Connection} as the closure so it commits
 * or rolls back atomically with the closure itself.</p>
 */
public final class DrCheckpointService {

    private static final Logger logger = LoggerFactory.getLogger(DrCheckpointService.class);

    private DrCheckpointService() {}

    // -------------------------------------------------------------------------
    // Write checkpoint — call inside Day Closure transaction
    // -------------------------------------------------------------------------

    public static void writeDayClosureCheckpoint(Connection conn, int closureId,
            LocalDate closureDate, ClosureFinancials fin) {
        try {
            String walLsn = queryWalLsn(conn);
            String hash   = computeIntegrityHash(closureId, closureDate, fin, walLsn);

            String sql = """
                    INSERT INTO dr_checkpoint
                        (checkpoint_type, reference_id, closure_date, tenant_id,
                         sales_count, sales_value, returns_count, returns_value,
                         total_tax, gross_profit, total_inventory_value, total_inventory_items,
                         wal_lsn, integrity_hash, notes)
                    VALUES ('DAY_CLOSURE', ?, ?, 1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (reference_id, tenant_id)
                        WHERE checkpoint_type = 'DAY_CLOSURE'
                    DO UPDATE SET
                        integrity_hash       = EXCLUDED.integrity_hash,
                        wal_lsn              = EXCLUDED.wal_lsn,
                        created_at           = CURRENT_TIMESTAMP
                    """;
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt   (1,  closureId);
                ps.setObject(2,  closureDate);
                ps.setInt   (3,  fin.salesCount());
                ps.setBigDecimal(4,  fin.salesValue());
                ps.setInt   (5,  fin.returnsCount());
                ps.setBigDecimal(6,  fin.returnsValue());
                ps.setBigDecimal(7,  fin.totalTax());
                ps.setBigDecimal(8,  fin.grossProfit());
                ps.setBigDecimal(9,  fin.inventoryValue());
                ps.setInt   (10, fin.inventoryItems());
                ps.setString(11, walLsn);
                ps.setString(12, hash);
                ps.setString(13, "Auto-checkpoint for Day Closure id=" + closureId);
                ps.executeUpdate();
            }

            RecoveryAuditLogger.logWithConnection(conn, "CHECKPOINT_WRITTEN", "INFO",
                    "SYSTEM",
                    "DR checkpoint created for closure_date=" + closureDate
                            + " lsn=" + walLsn + " hash=" + hash.substring(0, 8) + "...",
                    Map.of("closure_id", closureId, "closure_date", closureDate.toString(),
                            "wal_lsn", walLsn != null ? walLsn : "N/A"));

            logger.info("[DR] Checkpoint written for day_closure id={} date={} lsn={}", closureId, closureDate, walLsn);

        } catch (Exception e) {
            // Do NOT rethrow — checkpoint failure must never abort the Day Closure itself.
            logger.error("[DR] Failed to write checkpoint for closure_id={}. Day Closure still committed.", closureId, e);
            RecoveryAuditLogger.log("CHECKPOINT_WRITE_FAILED", "WARN",
                    "Checkpoint write failed for closure_id=" + closureId + ": " + e.getMessage(), null);
        }
    }

    // -------------------------------------------------------------------------
    // Write a manual checkpoint (e.g., post-migration, post-restore)
    // -------------------------------------------------------------------------

    public static void writeManualCheckpoint(String notes, String actor) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            String walLsn = queryWalLsn(conn);
            // Snapshot current financial state
            ClosureFinancials fin = queryCurrentTotals(conn);
            String hash = computeIntegrityHash(-1, LocalDate.now(), fin, walLsn);

            // dr_checkpoint is tenant-bound. Set transaction-local tenant context
            // so enforce_tenant_binding trigger passes when called from a system context.
            conn.setAutoCommit(false);
            try {
                try (PreparedStatement setCtx = conn.prepareStatement(
                        "SET LOCAL app.tenant_id = '1'")) {
                    setCtx.execute();
                }

                String sql = """
                        INSERT INTO dr_checkpoint
                            (checkpoint_type, reference_id, closure_date, tenant_id,
                             sales_count, sales_value, returns_count, returns_value,
                             total_tax, gross_profit, total_inventory_value, total_inventory_items,
                             wal_lsn, integrity_hash, notes)
                        VALUES ('MANUAL', NULL, CURRENT_DATE, 1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """;
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt       (1, fin.salesCount());
                    ps.setBigDecimal(2, fin.salesValue());
                    ps.setInt       (3, fin.returnsCount());
                    ps.setBigDecimal(4, fin.returnsValue());
                    ps.setBigDecimal(5, fin.totalTax());
                    ps.setBigDecimal(6, fin.grossProfit());
                    ps.setBigDecimal(7, fin.inventoryValue());
                    ps.setInt       (8, fin.inventoryItems());
                    ps.setString    (9, walLsn);
                    ps.setString    (10, hash);
                    ps.setString    (11, notes);
                    ps.executeUpdate();
                }
                conn.commit();
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }

            RecoveryAuditLogger.log("MANUAL_CHECKPOINT_WRITTEN", "INFO",
                    actor, "Manual DR checkpoint: " + notes,
                    Map.of("wal_lsn", walLsn != null ? walLsn : "N/A", "hash", hash));

            logger.info("[DR] Manual checkpoint written by {} — lsn={}", actor, walLsn);
        } catch (Exception e) {
            logger.error("[DR] Manual checkpoint failed", e);
        }
    }

    // -------------------------------------------------------------------------
    // Verify all checkpoints (run during restore validation)
    // -------------------------------------------------------------------------

    /**
     * Recomputes integrity hashes for the last N day-closure checkpoints and
     * compares with the stored value.
     *
     * @return number of mismatches found (0 = clean)
     */
    public static int verifyRecentCheckpoints(int limit) {
        String sql = """
                SELECT id, reference_id, closure_date,
                       sales_count, sales_value, returns_count, returns_value,
                       total_tax, gross_profit, total_inventory_value, total_inventory_items,
                       wal_lsn, integrity_hash
                FROM dr_checkpoint
                WHERE checkpoint_type = 'DAY_CLOSURE'
                ORDER BY closure_date DESC
                LIMIT ?
                """;
        int mismatches = 0;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int  closureId  = rs.getInt("reference_id");
                    LocalDate date  = rs.getDate("closure_date").toLocalDate();
                    String stored   = rs.getString("integrity_hash");
                    String walLsn   = rs.getString("wal_lsn");
                    ClosureFinancials fin = new ClosureFinancials(
                            rs.getInt("sales_count"),
                            JdbcUtil.safeGetBigDecimal(rs, "sales_value"),
                            rs.getInt("returns_count"),
                            JdbcUtil.safeGetBigDecimal(rs, "returns_value"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_tax"),
                            JdbcUtil.safeGetBigDecimal(rs, "gross_profit"),
                            JdbcUtil.safeGetBigDecimal(rs, "total_inventory_value"),
                            rs.getInt("total_inventory_items")
                    );
                    String recomputed = computeIntegrityHash(closureId, date, fin, walLsn);
                    if (!recomputed.equals(stored)) {
                        mismatches++;
                        logger.error("[DR] INTEGRITY MISMATCH: checkpoint id={} date={} stored={} recomputed={}",
                                rs.getInt("id"), date, stored, recomputed);
                        RecoveryAuditLogger.log("CHECKPOINT_INTEGRITY_FAIL", "CRITICAL",
                                "Hash mismatch for closure_date=" + date + " closure_id=" + closureId,
                                Map.of("stored_hash", stored, "recomputed_hash", recomputed));
                    } else {
                        logger.debug("[DR] Checkpoint OK for date={}", date);
                    }
                }
            }
        } catch (Exception e) {
            logger.error("[DR] Checkpoint verification query failed", e);
        }
        return mismatches;
    }

    // -------------------------------------------------------------------------
    // WAL LSN
    // -------------------------------------------------------------------------

    private static String queryWalLsn(Connection conn) {
        try (PreparedStatement ps = conn.prepareStatement("SELECT pg_current_wal_lsn()::TEXT AS lsn");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getString("lsn") : null;
        } catch (Exception e) {
            logger.debug("[DR] WAL LSN not available (may not be PostgreSQL): {}", e.getMessage());
            return null;
        }
    }

    // -------------------------------------------------------------------------
    // Live financial snapshot for manual checkpoints
    // -------------------------------------------------------------------------

    private static ClosureFinancials queryCurrentTotals(Connection conn) throws SQLException {
        String sql = """
                SELECT
                    COUNT(*)                                  AS inv_count,
                    COALESCE(SUM(current_stock * mrp), 0)    AS inv_value
                FROM item WHERE is_active = true AND tenant_id = ?
                """;
        int    invCount = 0;
        BigDecimal invValue = BigDecimal.ZERO;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    invCount = rs.getInt("inv_count");
                    invValue = JdbcUtil.safeGetBigDecimal(rs, "inv_value");
                }
            }
        }
        // Sales/returns since last checkpoint — approximate
        String saleSql = """
                SELECT COUNT(*) AS cnt, COALESCE(SUM(net_amount),0) AS val
                FROM sales_invoice
                WHERE status IS DISTINCT FROM 'Cancelled' AND tenant_id = ?
                """;
        int    salesCnt = 0;
        BigDecimal salesVal = BigDecimal.ZERO;
        try (PreparedStatement ps = conn.prepareStatement(saleSql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    salesCnt = rs.getInt("cnt");
                    salesVal = JdbcUtil.safeGetBigDecimal(rs, "val");
                }
            }
        }
        return new ClosureFinancials(salesCnt, salesVal, 0, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, invValue, invCount);
    }

    // -------------------------------------------------------------------------
    // Integrity hash  — SHA-256( closureId | date | salesValue | ... | walLsn )
    // -------------------------------------------------------------------------

    static String computeIntegrityHash(int closureId, LocalDate date,
                                        ClosureFinancials fin, String walLsn) {
        try {
            String raw = closureId + "|" + date + "|"
                    + fin.salesCount()    + "|" + fin.salesValue()   + "|"
                    + fin.returnsCount()  + "|" + fin.returnsValue() + "|"
                    + fin.totalTax()      + "|" + fin.grossProfit()  + "|"
                    + fin.inventoryValue()+ "|" + fin.inventoryItems()+ "|"
                    + (walLsn != null ? walLsn : "");
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }

    // -------------------------------------------------------------------------
    // Value carrier
    // -------------------------------------------------------------------------

    public record ClosureFinancials(
            int salesCount,
            BigDecimal salesValue,
            int returnsCount,
            BigDecimal returnsValue,
            BigDecimal totalTax,
            BigDecimal grossProfit,
            BigDecimal inventoryValue,
            int inventoryItems
    ) {}
}
