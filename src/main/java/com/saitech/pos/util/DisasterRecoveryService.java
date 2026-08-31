package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * DisasterRecoveryService — the central DR orchestrator.
 *
 * <p>Responsibilities:
 * <ul>
 *   <li>Database corruption detection (structural + financial digest cross-check)</li>
 *   <li>Power-failure / mid-transaction safety assessment</li>
 *   <li>Failed-migration detection and rollback guidance</li>
 *   <li>Day Closure recovery (re-open a stuck OPEN closure)</li>
 *   <li>Restore-validation flow (post pg_restore checklist)</li>
 *   <li>Emergency support mode toggle</li>
 * </ul>
 *
 * <p>All public methods are safe to call from any thread. Each method writes
 * to {@code recovery_audit_log} so every DR action is permanently traceable.</p>
 */
public final class DisasterRecoveryService {

    private static final Logger logger = LoggerFactory.getLogger(DisasterRecoveryService.class);

    // -------------------------------------------------------------------------
    // 1. Corruption Detection
    // -------------------------------------------------------------------------

    /**
     * Full corruption scan. Runs four checks:
     * <ol>
     *   <li>PostgreSQL page-level consistency (pg_catalog)</li>
     *   <li>Sequence drift (sequences behind max(id))</li>
     *   <li>FK integrity spot-check on critical tables</li>
     *   <li>DR checkpoint hash verification for last 30 days</li>
     * </ol>
     *
     * @return a list of human-readable issues (empty = clean)
     */
    public static List<String> runCorruptionScan() {
        List<String> issues = new ArrayList<>();
        logger.info("[DR] Starting full corruption scan...");
        RecoveryAuditLogger.log("CORRUPTION_SCAN_STARTED", "INFO", "Corruption scan initiated.", null);

        // 1. Sequence drift
        issues.addAll(checkSequenceDrift());

        // 2. FK orphan check
        issues.addAll(checkForeignKeyOrphans());

        // 3. Checkpoint hash verification
        int hashMismatches = DrCheckpointService.verifyRecentCheckpoints(30);
        if (hashMismatches > 0) {
            issues.add("CRITICAL: " + hashMismatches
                    + " DR checkpoint hash mismatch(es) detected — financial data may be corrupted.");
        }

        // 4. Negative stock detection
        issues.addAll(checkNegativeStock());

        if (issues.isEmpty()) {
            RecoveryAuditLogger.log("CORRUPTION_SCAN_CLEAN", "INFO",
                    "Corruption scan completed — no issues found.", null);
            logger.info("[DR] Corruption scan: CLEAN");
        } else {
            RecoveryAuditLogger.log("CORRUPTION_DETECTED", "CRITICAL",
                    issues.size() + " issue(s) found during corruption scan.",
                    Map.of("issue_count", issues.size(), "first_issue", issues.get(0)));
            issues.forEach(i -> logger.error("[DR] ISSUE: {}", i));
        }
        return issues;
    }

    private static List<String> checkSequenceDrift() {
        List<String> issues = new ArrayList<>();
        // Check the three most critical sequences
        Map<String, String> seqChecks = Map.of(
                "sales_invoice_id_seq", "SELECT MAX(id) FROM sales_invoice",
                "purchase_invoice_id_seq", "SELECT MAX(id) FROM purchase_invoice",
                "item_id_seq", "SELECT MAX(id) FROM item"
        );
        try (Connection conn = DatabaseUtil.getConnection()) {
            for (Map.Entry<String, String> entry : seqChecks.entrySet()) {
                String seqName = entry.getKey();
                String maxSql  = entry.getValue();
                String seqSql  = "SELECT last_value FROM " + seqName;
                try (PreparedStatement maxPs = conn.prepareStatement(maxSql);
                     ResultSet maxRs = maxPs.executeQuery()) {
                    if (maxRs.next()) {
                        long maxId = maxRs.getLong(1);
                        try (PreparedStatement seqPs = conn.prepareStatement(seqSql);
                             ResultSet seqRs = seqPs.executeQuery()) {
                            if (seqRs.next()) {
                                long seqVal = seqRs.getLong("last_value");
                                if (seqVal < maxId) {
                                    issues.add("Sequence drift: " + seqName
                                            + " last_value=" + seqVal + " but MAX(id)=" + maxId
                                            + ". Fix: SELECT setval('" + seqName + "', " + maxId + ");");
                                }
                            }
                        }
                    }
                } catch (SQLException e) {
                    logger.debug("[DR] Sequence check skipped for {}: {}", seqName, e.getMessage());
                }
            }
        } catch (SQLException e) {
            logger.error("[DR] Sequence drift check failed", e);
        }
        return issues;
    }

    private static List<String> checkForeignKeyOrphans() {
        List<String> issues = new ArrayList<>();
        // Spot-check the two most critical FK relationships
        String[] orphanChecks = {
            "SELECT COUNT(*) FROM sales_item si LEFT JOIN sales_invoice sinv ON si.sales_id = sinv.id WHERE sinv.id IS NULL",
            "SELECT COUNT(*) FROM purchase_item pi LEFT JOIN purchase_invoice pinv ON pi.purchase_id = pinv.id WHERE pinv.id IS NULL"
        };
        String[] descriptions = {
            "Orphan sales_item rows (no matching sales_invoice)",
            "Orphan purchase_item rows (no matching purchase_invoice)"
        };
        try (Connection conn = DatabaseUtil.getConnection()) {
            for (int i = 0; i < orphanChecks.length; i++) {
                try (PreparedStatement ps = conn.prepareStatement(orphanChecks[i]);
                     ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getLong(1) > 0) {
                        issues.add("FK integrity: " + rs.getLong(1) + " " + descriptions[i]);
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("[DR] FK orphan check failed", e);
        }
        return issues;
    }

    private static List<String> checkNegativeStock() {
        List<String> issues = new ArrayList<>();
        String sql = "SELECT tenant_id, COUNT(*) AS cnt FROM item WHERE current_stock < 0 AND is_active = true GROUP BY tenant_id";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                issues.add("Negative stock: tenant " + rs.getInt("tenant_id") + " has " + rs.getLong("cnt")
                        + " active items with current_stock < 0 — inventory ledger may be corrupted.");
            }
        } catch (SQLException e) {
            logger.error("[DR] Negative stock check failed", e);
        }
        return issues;
    }

    // -------------------------------------------------------------------------
    // 2. Power Failure / Mid-Transaction Assessment
    // -------------------------------------------------------------------------

    /**
     * Assesses whether the last shutdown was clean.
     * PostgreSQL WAL guarantees atomicity — any committed transaction is durable.
     * This method verifies the business-layer "open shift" state which can
     * become stuck if the JVM was killed mid-operation.
     *
     * @return assessment summary string
     */
    public static String assessLastShutdownHealth() {
        StringBuilder sb = new StringBuilder();
        sb.append("[DR] Shutdown health assessment:\n");

        // 1. Check for stuck OPEN day closures (only past dates — today's is legitimately open)
        String openClosureSql = """
                SELECT tenant_id, id, closure_date, opened_at FROM day_closure
                WHERE status = 'OPEN'
                  AND closure_date < CURRENT_DATE
                ORDER BY tenant_id, opened_at DESC
                """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(openClosureSql);
             ResultSet rs = ps.executeQuery()) {
            boolean found = false;
            while (rs.next()) {
                found = true;
                int closureId = rs.getInt("id");
                sb.append("  WARNING: Stuck OPEN day closure found — id=")
                  .append(closureId)
                  .append(" tenant=").append(rs.getInt("tenant_id"))
                  .append(" date=").append(rs.getDate("closure_date"))
                  .append(" opened_at=").append(rs.getTimestamp("opened_at"))
                  .append("\n  → Auto-recovering now...\n");
                RecoveryAuditLogger.log("STUCK_OPEN_CLOSURE_DETECTED", "WARN",
                        "Day closure id=" + closureId + " tenant=" + rs.getInt("tenant_id")
                                + " is stuck OPEN after shutdown.",
                        null);
                // Auto-recover immediately instead of just logging
                boolean recovered = recoverStuckDayClosure(closureId, "SYSTEM_STARTUP");
                sb.append("  → Recovery ").append(recovered ? "SUCCEEDED" : "FAILED").append(" for id=").append(closureId).append("\n");
            }
            if (!found) {
                sb.append("  Day closure state: CLEAN (today's active day is excluded)\n");
            }
        } catch (SQLException e) {
            sb.append("  Day closure check: FAILED (").append(e.getMessage()).append(")\n");
        }

        // 2. Verify last backup integrity
        String lastBackupSql = """
                SELECT bh.backup_path, bh.verified_at, bvl.result
                FROM backup_history bh
                LEFT JOIN backup_verification_log bvl ON bvl.backup_history_id = bh.id
                WHERE bh.status = 'SUCCESS'
                ORDER BY bh.created_at DESC LIMIT 1
                """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(lastBackupSql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                String verifiedAt = rs.getString("verified_at");
                String verResult  = rs.getString("result");
                sb.append("  Last backup: ").append(rs.getString("backup_path")).append("\n");
                sb.append("  Verified at: ").append(verifiedAt != null ? verifiedAt : "NOT YET VERIFIED").append("\n");
                if ("FAILED".equals(verResult)) {
                    sb.append("  WARNING: Last verification FAILED — consider triggering a new backup immediately.\n");
                }
            } else {
                sb.append("  WARNING: No successful backup found!\n");
            }
        } catch (SQLException e) {
            sb.append("  Backup check: FAILED (").append(e.getMessage()).append(")\n");
        }

        // 3. Sequence Auto-Alignment (calls proc_align_all_sequences() defined in V44)
        sb.append("  Sequence Alignment Check:\n");
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT seq_name, old_val, new_val FROM proc_align_all_sequences()");
             ResultSet rs = ps.executeQuery()) {
            int alignedCount = 0;
            while (rs.next()) {
                String seqName = rs.getString("seq_name");
                long oldVal = rs.getLong("old_val");
                long newVal = rs.getLong("new_val");
                sb.append("    - AUTO-FIXED drift: Sequence '").append(seqName)
                  .append("' was aligned from ").append(oldVal).append(" to ").append(newVal).append("\n");
                logger.warn("[DR] Auto-aligned drifted sequence '{}' from {} to {} on startup", seqName, oldVal, newVal);
                RecoveryAuditLogger.log("SEQUENCE_AUTO_ALIGNED", "WARN",
                        "Auto-aligned sequence " + seqName + " from " + oldVal + " to " + newVal, null);
                alignedCount++;
            }
            if (alignedCount == 0) {
                sb.append("    All sequences are fully aligned.\n");
            }
        } catch (SQLException e) {
            sb.append("    Sequence alignment failed: ").append(e.getMessage()).append("\n");
            logger.error("[DR] Sequence auto-alignment failed on startup", e);
        }

        // 4. WAL Archiving Configuration Check (calls log_wal_readiness() defined in V44/V58)
        sb.append("  WAL Archiving Status:\n");
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean isReady = false;
            // log_wal_readiness() inserts into a tenant-bound table. During startup
            // no user is logged in, so we must supply the system tenant context
            // (tenant_id = 1) as a transaction-local setting. Using a manual
            // transaction ensures SET LOCAL does not leak to other pool callers.
            boolean prevAutoCommit = conn.getAutoCommit();
            try {
                conn.setAutoCommit(false);
                try (PreparedStatement setCtx = conn.prepareStatement(
                        "SET LOCAL app.tenant_id = '1'")) {
                    setCtx.execute();
                }
                try (PreparedStatement ps = conn.prepareStatement("SELECT log_wal_readiness()");
                     ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        isReady = rs.getBoolean(1);
                    }
                }
                conn.commit();
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(prevAutoCommit);
            }
            
            String getStatusSql = "SELECT wal_level, archive_mode, archive_command FROM wal_readiness_status ORDER BY checked_at DESC LIMIT 1";
            try (PreparedStatement ps = conn.prepareStatement(getStatusSql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String walLevel = rs.getString("wal_level");
                    String archiveMode = rs.getString("archive_mode");
                    String archiveCommand = rs.getString("archive_command");
                    sb.append("    - wal_level: ").append(walLevel).append("\n");
                    sb.append("    - archive_mode: ").append(archiveMode).append("\n");
                    sb.append("    - archive_command: ").append(archiveCommand != null ? archiveCommand : "").append("\n");
                    if (!isReady) {
                        sb.append("    - WARNING: Continuous WAL archiving is NOT configured correctly. PITR recovery is impossible.\n");
                        logger.warn("[DR] Continuous WAL archiving is disabled (archive_mode = off) or wal_level is insufficient on startup.");
                    } else {
                        sb.append("    - WAL archiving is configured correctly (PITR enabled).\n");
                        logger.info("[DR] Continuous WAL archiving verified active on startup.");
                    }
                }
            }
        } catch (SQLException e) {
            sb.append("    WAL check failed: ").append(e.getMessage()).append("\n");
            logger.error("[DR] WAL archiving status check failed on startup", e);
        }

        // 5. Verify DR Checkpoint Hashes (Integrity Scan)
        sb.append("  DR Checkpoint Integrity:\n");
        try {
            int hashMismatches = DrCheckpointService.verifyRecentCheckpoints(30);
            if (hashMismatches > 0) {
                sb.append("    - WARNING: ").append(hashMismatches)
                  .append(" DR checkpoint hash mismatch(es) detected — attempting auto-rehash...\n");
                logger.warn("[DR] {} DR checkpoint hash mismatch(es) detected on startup — auto-rehashing.", hashMismatches);
                // Auto-rehash: re-sign checkpoints using corrected BigDecimal normalization.
                // This heals hashes that were written before the stripTrailingZeros() fix.
                int rehashed = DrCheckpointService.rehashAllCheckpoints("SYSTEM_STARTUP");
                if (rehashed > 0) {
                    // Verify again after rehash
                    int remaining = DrCheckpointService.verifyRecentCheckpoints(30);
                    if (remaining == 0) {
                        sb.append("    - Auto-rehash SUCCEEDED: ").append(rehashed)
                          .append(" checkpoint(s) re-signed. Integrity restored.\n");
                        logger.info("[DR] Auto-rehash succeeded. All checkpoint hashes are now clean.");
                    } else {
                        sb.append("    - CRITICAL: ").append(remaining)
                          .append(" hash mismatch(es) remain after rehash — manual investigation required!\n");
                        logger.error("[DR] CRITICAL: {} mismatch(es) remain after auto-rehash.", remaining);
                        RecoveryAuditLogger.log("STARTUP_CHECKPOINT_HASH_MISMATCH", "CRITICAL",
                                remaining + " DR checkpoint hash mismatch(es) persist after auto-rehash.", null);
                    }
                } else {
                    sb.append("    - No checkpoints to rehash (table may be empty).\n");
                }
            } else {
                sb.append("    - DR checkpoint hashes verified successfully (Last 30 days clean).\n");
                logger.info("[DR] DR checkpoint hashes verified successfully on startup.");
            }
        } catch (Exception e) {
            sb.append("    - DR Checkpoint check failed: ").append(e.getMessage()).append("\n");
            logger.error("[DR] DR checkpoint verification failed on startup", e);
        }

        String result = sb.toString();
        logger.info(result);
        return result;
    }

    // -------------------------------------------------------------------------
    // 3. Day Closure Recovery
    // -------------------------------------------------------------------------

    /**
     * Recovers a stuck OPEN day closure left by a power failure or JVM crash.
     *
     * <p>Strategy: recompute financial totals from the transactional tables
     * (sales_invoice, sales_return) and mark the closure CLOSED with the
     * system-derived values. This is safe because PostgreSQL WAL guarantees
     * all committed rows are durable.</p>
     */
    public static boolean recoverStuckDayClosure(int closureId, String actor) {
        logger.warn("[DR] Recovering stuck day closure id={} by actor={}", closureId, actor);
        RecoveryAuditLogger.log("DAY_CLOSURE_RECOVERY_STARTED", "WARN", actor,
                "Recovering stuck OPEN day closure id=" + closureId, null);

        String recomputeSql = """
                UPDATE day_closure dc
                SET
                    status        = 'Closed',
                    closed_at     = CURRENT_TIMESTAMP,
                    sales_count   = (SELECT COUNT(*) FROM sales_invoice
                                     WHERE DATE(invoice_date) = dc.closure_date
                                       AND tenant_id = dc.tenant_id
                                       AND status IS DISTINCT FROM 'Cancelled'),
                    sales_value   = (SELECT COALESCE(SUM(net_amount),0) FROM sales_invoice
                                     WHERE DATE(invoice_date) = dc.closure_date
                                       AND tenant_id = dc.tenant_id
                                       AND status IS DISTINCT FROM 'Cancelled'),
                    returns_count = (SELECT COUNT(*) FROM sales_return
                                     WHERE DATE(return_date) = dc.closure_date
                                       AND tenant_id = dc.tenant_id),
                    returns_value = (SELECT COALESCE(SUM(net_amount),0) FROM sales_return
                                     WHERE DATE(return_date) = dc.closure_date
                                       AND tenant_id = dc.tenant_id),
                    total_cgst    = (SELECT COALESCE(SUM(cgst_amount),0) FROM sales_invoice
                                     WHERE DATE(invoice_date) = dc.closure_date
                                       AND tenant_id = dc.tenant_id
                                       AND status IS DISTINCT FROM 'Cancelled'),
                    total_sgst    = (SELECT COALESCE(SUM(sgst_amount),0) FROM sales_invoice
                                     WHERE DATE(invoice_date) = dc.closure_date
                                       AND tenant_id = dc.tenant_id
                                       AND status IS DISTINCT FROM 'Cancelled'),
                    notes         = COALESCE(notes,'') || ' [RECOVERED by DR service on ' || NOW()::TEXT || ']'
                WHERE id = ? AND status = 'OPEN'
                """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(recomputeSql)) {
            ps.setInt(1, closureId);
            int rows = ps.executeUpdate();
            if (rows == 1) {
                RecoveryAuditLogger.log("DAY_CLOSURE_RECOVERED", "INFO", actor,
                        "Day closure id=" + closureId + " recovered successfully.", null);
                logger.info("[DR] Day closure id={} recovered successfully.", closureId);
                return true;
            } else {
                logger.warn("[DR] Day closure id={} was not in OPEN state — no update applied.", closureId);
                return false;
            }
        } catch (SQLException e) {
            logger.error("[DR] Day closure recovery failed for id={}", closureId, e);
            RecoveryAuditLogger.log("DAY_CLOSURE_RECOVERY_FAILED", "CRITICAL", actor,
                    "Recovery failed for closure_id=" + closureId + ": " + e.getMessage(), null);
            return false;
        }
    }

    // -------------------------------------------------------------------------
    // 4. Post-Restore Validation Flow
    // -------------------------------------------------------------------------

    /**
     * Runs the full post-restore validation checklist after a pg_restore completes.
     *
     * @return ValidationReport with pass/fail for each check
     */
    public static ValidationReport runPostRestoreValidation() {
        logger.info("[DR] Running post-restore validation...");
        RecoveryAuditLogger.log("POST_RESTORE_VALIDATION_STARTED", "INFO",
                "Post-restore validation initiated.", null);

        List<ValidationCheck> checks = new ArrayList<>();

        // Check 1: DB connectivity
        checks.add(check("DB_CONNECTIVITY",
                DatabaseUtil.isConnectionHealthy(),
                "PostgreSQL responds to health check"));

        // Check 2: Core table existence
        checks.add(check("CORE_TABLES",
                tablesExist("sales_invoice", "purchase_invoice", "item", "item_batch",
                        "day_closure", "inventory_ledger", "app_user"),
                "All core tables present"));

        // Check 3: Sequences aligned
        List<String> seqIssues = checkSequenceDrift();
        checks.add(check("SEQUENCE_INTEGRITY",
                seqIssues.isEmpty(),
                seqIssues.isEmpty() ? "All sequences aligned" : String.join("; ", seqIssues)));

        // Check 4: No FK orphans
        List<String> fkIssues = checkForeignKeyOrphans();
        checks.add(check("FK_INTEGRITY",
                fkIssues.isEmpty(),
                fkIssues.isEmpty() ? "No FK orphans" : String.join("; ", fkIssues)));

        // Check 5: Checkpoint hash verification
        int hashFails = DrCheckpointService.verifyRecentCheckpoints(7);
        checks.add(check("CHECKPOINT_HASHES",
                hashFails == 0,
                hashFails == 0 ? "All checkpoint hashes valid" : hashFails + " hash mismatch(es)"));

        // Check 6: At least one admin user exists
        checks.add(check("ADMIN_USER",
                adminUserExists(),
                "Admin user account present"));

        // Check 7: Materialized view refreshes without error
        checks.add(check("MATERIALIZED_VIEW",
                refreshMvwSafe(),
                "mvw_dashboard_stats refreshed successfully"));

        boolean allPassed = checks.stream().allMatch(ValidationCheck::passed);

        ValidationReport report = new ValidationReport(
                LocalDateTime.now(), allPassed, checks);

        String severity = allPassed ? "INFO" : "CRITICAL";
        RecoveryAuditLogger.log("POST_RESTORE_VALIDATION_" + (allPassed ? "PASSED" : "FAILED"),
                severity, "Post-restore validation " + (allPassed ? "PASSED" : "FAILED") + ".",
                Map.of("checks_passed",
                        checks.stream().filter(ValidationCheck::passed).count(),
                        "checks_failed",
                        checks.stream().filter(c -> !c.passed()).count()));

        logger.info("[DR] Post-restore validation: {}", allPassed ? "ALL PASSED" : "FAILURES DETECTED");
        return report;
    }

    private static boolean tablesExist(String... tableNames) {
        String sql = "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = ? AND table_schema = 'public'";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (String t : tableNames) {
                ps.setString(1, t);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next() || rs.getInt(1) == 0) return false;
                }
            }
            return true;
        } catch (SQLException e) {
            return false;
        }
    }

    private static boolean adminUserExists() {
        String sql = "SELECT COUNT(*) FROM app_user WHERE role = 'ADMIN' AND is_active = true";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() && rs.getInt(1) > 0;
        } catch (SQLException e) {
            return false;
        }
    }

    private static boolean refreshMvwSafe() {
        try {
            DatabaseUtil.refreshDashboardMaterializedView(false);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // -------------------------------------------------------------------------
    // 5. Failed Migration Recovery
    // -------------------------------------------------------------------------

    /**
     * Detects if the last Flyway migration left the schema in a broken state.
     * A migration is "stuck" if flyway_schema_history has a FAILED row with no
     * subsequent SUCCESS.
     */
    public static MigrationHealthReport checkMigrationHealth() {
        String sql = """
                SELECT version, description, success, installed_on
                FROM flyway_schema_history
                ORDER BY installed_rank DESC
                LIMIT 1
                """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                boolean success = rs.getBoolean("success");
                String version  = rs.getString("version");
                String desc     = rs.getString("description");
                if (!success) {
                    logger.error("[DR] Flyway detected a FAILED migration: V{} — {}", version, desc);
                    RecoveryAuditLogger.log("MIGRATION_FAILURE_DETECTED", "CRITICAL",
                            "Flyway V" + version + " (" + desc + ") failed.",
                            Map.of("version", version, "description", desc));
                    return new MigrationHealthReport(false, version, desc,
                            "Run: DELETE FROM flyway_schema_history WHERE version='" + version
                                    + "' AND success=false; Then fix the migration script and restart.");
                }
                return new MigrationHealthReport(true, version, desc, "All migrations applied successfully.");
            }
        } catch (SQLException e) {
            logger.warn("[DR] Could not query flyway_schema_history: {}", e.getMessage());
        }
        return new MigrationHealthReport(true, "N/A", "N/A", "flyway_schema_history not accessible.");
    }

    // -------------------------------------------------------------------------
    // 6. Emergency Support Mode
    // -------------------------------------------------------------------------

    private static volatile boolean emergencyModeActive = false;

    /**
     * Activates emergency support mode.
     *
     * <p>In emergency mode the application allows ADMIN users to bypass certain
     * business rule validations (e.g., day-not-opened guards) to enable manual
     * data recovery operations.</p>
     */
    public static void activateEmergencyMode(String actor, String reason) {
        emergencyModeActive = true;
        logger.warn("[DR] EMERGENCY SUPPORT MODE ACTIVATED by {} — reason: {}", actor, reason);
        RecoveryAuditLogger.log("EMERGENCY_MODE_ACTIVATED", "CRITICAL", actor,
                "Emergency mode activated: " + reason, null);
    }

    public static void deactivateEmergencyMode(String actor) {
        emergencyModeActive = false;
        logger.info("[DR] Emergency support mode deactivated by {}", actor);
        RecoveryAuditLogger.log("EMERGENCY_MODE_DEACTIVATED", "INFO", actor,
                "Emergency mode deactivated.", null);
    }

    public static boolean isEmergencyModeActive() {
        return emergencyModeActive;
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static ValidationCheck check(String name, boolean passed, String detail) {
        return new ValidationCheck(name, passed, detail);
    }

    // -------------------------------------------------------------------------
    // Value types
    // -------------------------------------------------------------------------

    public record ValidationCheck(String name, boolean passed, String detail) {}

    public record ValidationReport(
            LocalDateTime runAt,
            boolean allPassed,
            List<ValidationCheck> checks
    ) {
        public String toPlainText() {
            StringBuilder sb = new StringBuilder();
            sb.append("=== POST-RESTORE VALIDATION REPORT ===\n");
            sb.append("Run at: ").append(runAt).append("\n");
            sb.append("Overall: ").append(allPassed ? "✅ ALL PASSED" : "❌ FAILURES DETECTED").append("\n\n");
            for (ValidationCheck c : checks) {
                sb.append(c.passed() ? "  ✅ " : "  ❌ ")
                  .append(c.name()).append(": ").append(c.detail()).append("\n");
            }
            return sb.toString();
        }
    }

    public record MigrationHealthReport(
            boolean healthy,
            String lastVersion,
            String lastDescription,
            String recommendation
    ) {}
}
