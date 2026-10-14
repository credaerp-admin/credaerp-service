package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * BackupVerificationService — automated daily integrity probes.
 *
 * <p>Runs every 24 hours (scheduled by DatabaseInitializer) and:
 * <ol>
 *   <li>Finds the latest unverified SUCCESS backup in backup_history.</li>
 *   <li>Recomputes its SHA-256 checksum and compares with the stored value.</li>
 *   <li>Runs {@code pg_restore --list} to enumerate all objects — confirms
 *       the custom-format archive is structurally intact.</li>
 *   <li>Writes the result to backup_verification_log.</li>
 *   <li>Stamps the backup_history row with verified_at.</li>
 *   <li>Emits a CRITICAL entry to recovery_audit_log on any failure.</li>
 * </ol>
 */
public class BackupVerificationService {

    private static final Logger logger = LoggerFactory.getLogger(BackupVerificationService.class);
    private static final AtomicBoolean running = new AtomicBoolean(false);

    // -------------------------------------------------------------------------
    // Public entry point — called by DatabaseInitializer scheduler
    // -------------------------------------------------------------------------

    public static void runDailyVerification() {
        if (!running.compareAndSet(false, true)) {
            logger.debug("Backup verification already running — skipping duplicate trigger.");
            return;
        }
        try {
            logger.info("Starting automated daily backup verification...");
            BackupRecord latest = findLatestUnverifiedBackup();
            if (latest == null) {
                logger.info("No unverified successful backup found — nothing to verify.");
                RecoveryAuditLogger.log("BACKUP_VERIFICATION_SKIPPED", "INFO",
                        "No unverified backup available.", null);
                return;
            }
            verifyBackup(latest);
        } catch (Exception e) {
            logger.error("Backup verification failed unexpectedly", e);
            RecoveryAuditLogger.log("BACKUP_VERIFICATION_ERROR", "CRITICAL",
                    "Verification threw an unexpected exception: " + e.getMessage(), null);
        } finally {
            running.set(false);
        }
    }

    // -------------------------------------------------------------------------
    // Core verification logic
    // -------------------------------------------------------------------------

    private static void verifyBackup(BackupRecord rec) {
        long startMs = System.currentTimeMillis();
        String checksum = null;
        int objectCount = -1;
        String errorDetail = null;
        String result = "PASSED";

        File backupFile = new File(rec.backupPath());
        if (!backupFile.exists() || !backupFile.isFile()) {
            result = "FAILED";
            errorDetail = "Backup file not found on disk: " + rec.backupPath();
            logger.error("[DR] {}", errorDetail);
        } else {
            // Step 1: SHA-256 checksum
            try {
                checksum = computeSha256(backupFile);
                // If a prior checksum exists, validate it hasn't changed
                if (rec.storedChecksum() != null && !rec.storedChecksum().equals(checksum)) {
                    result = "FAILED";
                    errorDetail = "CHECKSUM MISMATCH — file may be corrupted or tampered. "
                            + "Expected=" + rec.storedChecksum() + " Got=" + checksum;
                    logger.error("[DR] {}", errorDetail);
                }
            } catch (Exception e) {
                result = "FAILED";
                errorDetail = "SHA-256 computation failed: " + e.getMessage();
                logger.error("[DR] Checksum failed for {}", rec.backupPath(), e);
            }

            // Step 2: pg_restore structural probe (only if checksum passed)
            if ("PASSED".equals(result)) {
                try {
                    objectCount = runPgRestoreList(rec.backupPath());
                    if (objectCount < 1) {
                        result = "FAILED";
                        errorDetail = "pg_restore --list returned 0 objects — archive is empty or invalid.";
                        logger.error("[DR] {}", errorDetail);
                    } else {
                        logger.info("[DR] Backup verified: {} objects found in {}", objectCount, rec.backupPath());
                    }
                } catch (java.io.IOException e) {
                    // The backup file may be healthy even when the desktop
                    // process cannot locate the PostgreSQL client utilities.
                    // Keep it unverified so the next scheduled run can retry
                    // after PostgreSQL is installed/configured.
                    result = "SKIPPED";
                    errorDetail = "pg_restore is unavailable. Install PostgreSQL client tools or configure "
                            + "-Dcredaerp.postgres.bin=/path/to/postgresql/bin. Details: " + e.getMessage();
                    logger.warn("[DR] {}", errorDetail);
                } catch (Exception e) {
                    result = "FAILED";
                    errorDetail = "pg_restore probe failed: " + e.getMessage();
                    logger.error("[DR] pg_restore probe failed for {}", rec.backupPath(), e);
                }
            }
        }

        long durationMs = System.currentTimeMillis() - startMs;

        // Step 3: Write verification log
        writeVerificationLog(rec, checksum, objectCount, result, errorDetail,
                backupFile.exists() ? backupFile.length() : 0L, (int) durationMs);

        // Step 4: Stamp only completed probes. An unavailable local client
        // must remain retryable on the next scheduled verification.
        if (!"SKIPPED".equals(result)) {
            stampBackupHistoryVerified(rec.id(), checksum, result);
        }

        // Step 5: Audit log
        if ("PASSED".equals(result)) {
            RecoveryAuditLogger.log("BACKUP_VERIFIED", "INFO",
                    "Backup OK: " + objectCount + " objects, checksum=" + checksum, null);
        } else if ("SKIPPED".equals(result)) {
            RecoveryAuditLogger.log("BACKUP_VERIFICATION_SKIPPED", "WARNING", errorDetail, null);
        } else {
            RecoveryAuditLogger.log("BACKUP_VERIFICATION_FAILED", "CRITICAL",
                    "Backup FAILED verification: " + errorDetail, null);
        }
    }

    // -------------------------------------------------------------------------
    // SHA-256 checksum
    // -------------------------------------------------------------------------

    static String computeSha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[65536];
        try (FileInputStream fis = new FileInputStream(file)) {
            int bytesRead;
            while ((bytesRead = fis.read(buffer)) != -1) {
                digest.update(buffer, 0, bytesRead);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    // -------------------------------------------------------------------------
    // pg_restore structural probe
    // -------------------------------------------------------------------------

    private static int runPgRestoreList(String backupPath) throws Exception {
        String pgRestore = resolvePgRestorePath();
        ProcessBuilder pb = new ProcessBuilder(pgRestore, "--list", backupPath);
        pb.redirectErrorStream(false);
        Process process = pb.start();

        int lineCount = 0;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith(";")) { // skip comments
                    lineCount++;
                }
            }
        }
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new RuntimeException("pg_restore --list exited with code " + exitCode);
        }
        return lineCount;
    }

    private static String resolvePgRestorePath() {
        // Keep verification on the same resolver used by pg_dump and restore.
        // A separate resolver previously fell back to bare "pg_restore", which
        // fails when the desktop app is launched without the shell PATH.
        return BackupManager.resolvePgToolPath("pg_restore");
    }

    // -------------------------------------------------------------------------
    // Database writes
    // -------------------------------------------------------------------------

    private static BackupRecord findLatestUnverifiedBackup() {
        String sql = """
                SELECT id, backup_path, file_checksum
                FROM backup_history
                WHERE status = 'SUCCESS'
                  AND verified_at IS NULL
                ORDER BY created_at DESC
                LIMIT 1
                """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                return new BackupRecord(rs.getInt("id"),
                        rs.getString("backup_path"),
                        rs.getString("file_checksum"));
            }
        } catch (SQLException e) {
            logger.error("Could not query backup_history for unverified backups", e);
        }
        return null;
    }

    private static void writeVerificationLog(BackupRecord rec, String checksum,
            int objectCount, String result, String errorDetail,
            long fileSizeBytes, int durationMs) {
        String sql = """
                INSERT INTO backup_verification_log
                    (backup_history_id, backup_path, verification_method, result,
                     file_size_bytes, file_checksum, object_count, duration_ms, error_detail, tenant_id)
                VALUES (?, ?, 'PG_RESTORE_LIST', ?, ?, ?, ?, ?, ?, 1)
                """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, rec.id());
            ps.setString(2, rec.backupPath());
            ps.setString(3, result);
            ps.setLong(4, fileSizeBytes);
            ps.setString(5, checksum);
            if (objectCount >= 0) ps.setInt(6, objectCount); else ps.setNull(6, java.sql.Types.INTEGER);
            ps.setInt(7, durationMs);
            ps.setString(8, errorDetail);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Failed to write backup_verification_log", e);
        }
    }

    private static void stampBackupHistoryVerified(int id, String checksum, String verificationResult) {
        String sql = """
                UPDATE backup_history
                   SET verified_at   = CURRENT_TIMESTAMP,
                       file_checksum = COALESCE(file_checksum, ?)
                 WHERE id = ?
                """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, checksum);
            ps.setInt(2, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Failed to stamp backup_history.verified_at for id={}", id, e);
        }
    }

    // -------------------------------------------------------------------------
    // Backup rotation — enforces retention policy
    // -------------------------------------------------------------------------

    /**
     * Deletes backup files (and their history rows) older than retentionDays.
     * Called automatically after every successful backup (via BackupManager).
     */
    public static void enforceRetentionPolicy(int retentionDays) {
        String sql = """
                SELECT id, backup_path FROM backup_history
                WHERE created_at < (CURRENT_TIMESTAMP - INTERVAL '1 day' * ?)
                  AND status = 'SUCCESS'
                """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, retentionDays);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int historyId = rs.getInt("id");
                    String path = rs.getString("backup_path");
                    File f = new File(path);
                    boolean deleted = !f.exists() || f.delete();
                    if (deleted) {
                        markBackupHistoryExpired(conn, historyId);
                        logger.info("[DR-Retention] Deleted expired backup: {}", path);
                    } else {
                        logger.warn("[DR-Retention] Could not delete expired backup file: {}", path);
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Retention policy enforcement failed", e);
        }
    }

    private static void markBackupHistoryExpired(Connection conn, int historyId) {
        String sql = "UPDATE backup_history SET status = 'EXPIRED', notes = COALESCE(notes,'') || ' [EXPIRED by retention policy]' WHERE id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, historyId);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.warn("Could not mark backup_history id={} as EXPIRED", historyId, e);
        }
    }

    // -------------------------------------------------------------------------
    // Record carrier
    // -------------------------------------------------------------------------

    record BackupRecord(int id, String backupPath, String storedChecksum) {}
}
