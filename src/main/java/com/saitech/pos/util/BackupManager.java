package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Database backup utility using pg_dump for automated/manual backups.
 * Logs backup history to the backup_history table.
 */
public class BackupManager {
    private static final Logger logger = LoggerFactory.getLogger(BackupManager.class);
    private static final int PROCESS_OUTPUT_LIMIT = 3000;

    public enum BackupTrigger {
        MANUAL("Manual"),
        SCHEDULED("Scheduled"),
        STARTUP_CATCH_UP("Startup Catch-up"),
        EXIT("Exit"),
        UPDATE_PRE_INSTALL("Software Update Pre-Install");

        private final String label;

        BackupTrigger(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /**
     * Perform a full database backup using pg_dump asynchronously.
     */
    public static void performBackupAsync(java.util.function.Consumer<String> onComplete) {
        AppExecutor.execute(() -> {
            String result = performBackup(BackupTrigger.MANUAL);
            if (onComplete != null) {
                javafx.application.Platform.runLater(() -> onComplete.accept(result));
            }
        });
    }

    /**
     * Perform a full database backup using pg_dump.
     *
     * @return the backup file path if successful, null otherwise
     */
    public static String performBackup() {
        return performBackup(BackupTrigger.MANUAL);
    }

    public static String performBackup(BackupTrigger trigger) {
        if (!isPostgresConfigured()) {
            logger.warn("Database backup is only supported for PostgreSQL. Current JDBC URL: {}", Constants.DB_URL);
            return null;
        }
        String backupDir = getBackupDirectory();
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        String backupFile = backupDir + File.separator + "pos_backup_" + timestamp + ".backup";

        try {
            // Ensure backup directory exists
            File dir = new File(backupDir);
            if (!dir.exists()) {
                dir.mkdirs();
            }

            // Build pg_dump command using bundled binary when available
            String dbUrl = Constants.DB_URL;
            String dbUser = Constants.DB_USER;
            String dbPassword = Constants.DB_PASSWORD;

            // Extract host, port, database from JDBC URL
            String[] urlParts = dbUrl.replace("jdbc:postgresql://", "").split("[:/\\?]");
            String host     = urlParts.length > 0 ? urlParts[0] : "127.0.0.1";
            String port     = urlParts.length > 1 ? urlParts[1] : "5432";
            String database = urlParts.length > 2 ? urlParts[2].replaceAll("\\?.*", "") : "pos_db";

            String pgDump = resolvePgToolPath("pg_dump");
            // Exclude license_info table data from logical backups to avoid overwriting active license keys on restore
            ProcessBuilder pb = new ProcessBuilder(
                    pgDump,
                    "-h", host,
                    "-p", port,
                    "-U", dbUser,
                    "-F", "c", "-b", "-v", "-f", backupFile,
                    "--exclude-table-data=license_info",
                    database
            );

            pb.environment().put("PGPASSWORD", dbPassword);
            pb.redirectErrorStream(true);

            Process process = pb.start();

            StringBuilder processOutput = new StringBuilder();
            // Log output in real-time to debug log but don't block
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    appendProcessOutput(processOutput, line);
                }
            }

            int exitCode = process.waitFor();

            if (exitCode == 0) {
                File backup = new File(backupFile);
                long fileSize = backup.length();
                logBackupHistory(backupFile, fileSize, "SUCCESS",
                        buildBackupNotes(trigger, "Backup completed", processOutput));
                
                // Immediately verify the newly created backup
                try {
                    logger.info("Triggering immediate post-backup verification...");
                    BackupVerificationService.runDailyVerification();
                } catch (Exception ve) {
                    logger.error("Immediate post-backup verification failed", ve);
                }

                BackupVerificationService.enforceRetentionPolicy(30); // Keep last 30 days (DB-driven retention)
                return backupFile;
            } else {
                logBackupHistory(backupFile, 0, "FAILED",
                        buildBackupNotes(trigger, "pg_dump exit code: " + exitCode, processOutput));
                return null;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            logBackupHistory(backupFile, 0, "FAILED", trigger.label() + " backup interrupted.");
            logger.error("Database backup interrupted", e);
            return null;
        } catch (Exception e) {
            logBackupHistory(backupFile, 0, "FAILED", buildBackupNotes(trigger, e.getMessage(), null));
            logger.error("Database backup failed", e);
            return null;
        }
    }

    public static LocalDateTime getLastSuccessfulBackupTime() {
        // OPTIMIZATION: Use index on (status, created_at DESC) for fast lookup
        String sql = "SELECT created_at AS last_backup FROM backup_history WHERE status = 'SUCCESS' ORDER BY created_at DESC LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                java.sql.Timestamp timestamp = rs.getTimestamp("last_backup");
                return timestamp != null ? timestamp.toLocalDateTime() : null;
            }
        } catch (SQLException e) {
            logger.error("Error loading last successful backup time", e);
        }
        return null;
    }

    /**
     * Restore a database from a backup file.
     *
     * @param backupFilePath path to the backup file
     * @return true if successful
     */
    public static boolean restoreBackup(String backupFilePath) {
        if (!isPostgresConfigured()) {
            logger.warn("Database restore is only supported for PostgreSQL. Current JDBC URL: {}", Constants.DB_URL);
            return false;
        }
        try {
            File backupFile = new File(backupFilePath);
            if (!backupFile.exists()) {
                logger.error("Backup file not found: {}", backupFilePath);
                return false;
            }

            String dbUrl = Constants.DB_URL;
            String dbUser = Constants.DB_USER;
            String dbPassword = Constants.DB_PASSWORD;

            String[] urlParts = dbUrl.replace("jdbc:postgresql://", "").split("[:/\\?]");
            String host     = urlParts.length > 0 ? urlParts[0] : "127.0.0.1";
            String port     = urlParts.length > 1 ? urlParts[1] : "5432";
            String database = urlParts.length > 2 ? urlParts[2].replaceAll("\\?.*", "") : "pos_db";

            // ── STEP 1: Save current license rows before restore.
            // pg_restore will overwrite license_info with the backup's (old) license data,
            // which causes the app to fail after restore if the license key changed.
            // We save the current rows and re-insert them after restore completes.
            java.util.List<java.util.Map<String, Object>> savedLicense = saveLicenseRows();
            logger.info("[Restore] Saved {} license_info row(s) for post-restore reinsertion.", savedLicense.size());

            // ── STEP 2: Run pg_restore
            ProcessBuilder pb = createRestoreProcessBuilder(host, port, dbUser, database, backupFilePath);
            pb.environment().put("PGPASSWORD", dbPassword);
            pb.redirectErrorStream(true);

            // CRITICAL: Close the database connection pool before restore.
            // pg_restore drops and recreates tables. Active connections will lock the database,
            // causing the restore to fail and corrupting the state.
            DatabaseUtil.closePool();

            Process process = pb.start();

            // CRITICAL: Must drain stdout on a background thread to avoid pipe-buffer deadlock.
            // If nobody reads the pipe and it fills, pg_restore blocks — mutual deadlock with waitFor().
            StringBuilder outputCapture = new StringBuilder();
            Thread outputDrainer = new Thread(() -> {
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(process.getInputStream()))) {
                    String line;
                    int lineCount = 0;
                    while ((line = reader.readLine()) != null) {
                        if (lineCount++ < 200) {
                            outputCapture.append(line).append("\n");
                        }
                    }
                } catch (java.io.IOException ignored) {}
            });
            outputDrainer.setDaemon(true);
            outputDrainer.start();

            int exitCode = process.waitFor();
            outputDrainer.join(5000);

            if (exitCode != 0) {
                String output = outputCapture.toString();
                logger.error("Database restore failed. Exit code: {}. pg_restore output:\n{}", exitCode, output);
                return false;
            }

            logger.info("Database restored successfully from: {}", backupFilePath);

            // ── STEP 3: Re-apply the saved license so the current activation is preserved.
            if (!savedLicense.isEmpty()) {
                reinsertLicenseRows(savedLicense);
                logger.info("[Restore] Re-inserted {} license_info row(s) — current license preserved.", savedLicense.size());
            } else {
                logger.warn("[Restore] No pre-restore license found. App will require re-activation after restart.");
            }

            return true;

        } catch (Exception e) {
            logger.error("Database restore failed", e);
            return false;
        }
    }

    /** Reads all license_info rows as raw maps before restore wipes them. */
    private static java.util.List<java.util.Map<String, Object>> saveLicenseRows() {
        java.util.List<java.util.Map<String, Object>> rows = new java.util.ArrayList<>();
        String sql = "SELECT license_key, pharmacy_name, activation_date, expiry_date, hardware_fingerprint, " +
                     "license_type, max_users, last_validated_at, tenant_id, last_notified_milestone, " +
                     "pending_license_key, pending_pharmacy_name, pending_activation_date, pending_expiry_date, " +
                     "pending_hardware_fingerprint, pending_license_type, pending_max_users, pending_product_profile, " +
                     "pending_created_at FROM license_info";
        try (java.sql.Connection conn = DatabaseUtil.getConnection();
             java.sql.PreparedStatement ps = conn.prepareStatement(sql);
             java.sql.ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
                row.put("license_key",             rs.getString("license_key"));
                row.put("pharmacy_name",            rs.getString("pharmacy_name"));
                row.put("activation_date",          rs.getDate("activation_date"));
                row.put("expiry_date",              rs.getDate("expiry_date"));
                row.put("hardware_fingerprint",     rs.getString("hardware_fingerprint"));
                row.put("license_type",             rs.getString("license_type"));
                row.put("max_users",                rs.getInt("max_users"));
                row.put("last_validated_at",        rs.getTimestamp("last_validated_at"));
                row.put("tenant_id",                rs.getInt("tenant_id"));
                row.put("last_notified_milestone",  rs.getInt("last_notified_milestone"));
                row.put("pending_license_key",       rs.getString("pending_license_key"));
                row.put("pending_pharmacy_name",      rs.getString("pending_pharmacy_name"));
                row.put("pending_activation_date",    rs.getDate("pending_activation_date"));
                row.put("pending_expiry_date",        rs.getDate("pending_expiry_date"));
                row.put("pending_hardware_fingerprint", rs.getString("pending_hardware_fingerprint"));
                row.put("pending_license_type",       rs.getString("pending_license_type"));
                row.put("pending_max_users",          rs.getObject("pending_max_users"));
                row.put("pending_product_profile",    rs.getString("pending_product_profile"));
                row.put("pending_created_at",         rs.getTimestamp("pending_created_at"));
                rows.add(row);
            }
        } catch (Exception e) {
            logger.warn("[Restore] Could not save license_info before restore: {}", e.getMessage());
        }
        return rows;
    }

    /** Re-inserts the saved license rows after restore, replacing whatever the backup had. */
    private static void reinsertLicenseRows(java.util.List<java.util.Map<String, Object>> rows) {
        String deleteSql = "DELETE FROM license_info";
        String insertSql = "INSERT INTO license_info (license_key, pharmacy_name, activation_date, expiry_date, " +
                           "hardware_fingerprint, license_type, max_users, last_validated_at, tenant_id, last_notified_milestone, " +
                           "pending_license_key, pending_pharmacy_name, pending_activation_date, pending_expiry_date, " +
                           "pending_hardware_fingerprint, pending_license_type, pending_max_users, pending_product_profile, pending_created_at) " +
                           "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (java.sql.Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Bypass RLS for this maintenance operation using the first row's tenant_id
                int tenantId = rows.isEmpty() ? 1 : (int) rows.get(0).get("tenant_id");
                try (java.sql.PreparedStatement ps = conn.prepareStatement("SET LOCAL app.tenant_id = '" + tenantId + "'")) {
                    ps.execute();
                }
                try (java.sql.PreparedStatement ps = conn.prepareStatement(deleteSql)) {
                    ps.executeUpdate();
                }
                try (java.sql.PreparedStatement ps = conn.prepareStatement(insertSql)) {
                    for (java.util.Map<String, Object> row : rows) {
                        ps.setString(1, (String) row.get("license_key"));
                        ps.setString(2, (String) row.get("pharmacy_name"));
                        ps.setDate(3, (java.sql.Date) row.get("activation_date"));
                        ps.setDate(4, (java.sql.Date) row.get("expiry_date"));
                        ps.setString(5, (String) row.get("hardware_fingerprint"));
                        ps.setString(6, (String) row.get("license_type"));
                        ps.setObject(7, row.get("max_users"));
                        ps.setTimestamp(8, (java.sql.Timestamp) row.get("last_validated_at"));
                        ps.setInt(9, (int) row.get("tenant_id"));
                        ps.setObject(10, row.get("last_notified_milestone"));
                        ps.setString(11, (String) row.get("pending_license_key"));
                        ps.setString(12, (String) row.get("pending_pharmacy_name"));
                        ps.setDate(13, (java.sql.Date) row.get("pending_activation_date"));
                        ps.setDate(14, (java.sql.Date) row.get("pending_expiry_date"));
                        ps.setString(15, (String) row.get("pending_hardware_fingerprint"));
                        ps.setString(16, (String) row.get("pending_license_type"));
                        ps.setObject(17, row.get("pending_max_users"));
                        ps.setString(18, (String) row.get("pending_product_profile"));
                        ps.setTimestamp(19, (java.sql.Timestamp) row.get("pending_created_at"));
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                conn.commit();
            } catch (Exception e) {
                conn.rollback();
                logger.error("[Restore] Failed to re-insert license_info after restore", e);
            }
        } catch (Exception e) {
            logger.error("[Restore] Could not connect to re-insert license_info after restore", e);
        }
    }


    /**
     * Log backup operation to the backup_history table.
     */
    private static void logBackupHistory(String backupPath, long fileSize, String status, String notes) {
        String sql = "INSERT INTO backup_history (backup_type, backup_path, file_size, status, created_by, notes, created_at, tenant_id) " +
                "VALUES ('FULL', ?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, backupPath);
            ps.setLong(2, fileSize);
            ps.setString(3, status);
            ps.setObject(4, SessionManager.getCurrentUser() != null ?
                    SessionManager.getCurrentUser().getId() : null);
            ps.setString(5, notes);
            ps.setObject(6, LocalDateTime.now());
            ps.setInt(7, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error logging backup history", e);
        }
    }

    private static void appendProcessOutput(StringBuilder processOutput, String line) {
        if (line == null || processOutput.length() >= PROCESS_OUTPUT_LIMIT) {
            return;
        }

        if (processOutput.length() > 0) {
            processOutput.append(System.lineSeparator());
        }
        if (line.length() + processOutput.length() <= PROCESS_OUTPUT_LIMIT) {
            processOutput.append(line);
            return;
        }

        int remaining = PROCESS_OUTPUT_LIMIT - processOutput.length();
        if (remaining > 0) {
            processOutput.append(line, 0, remaining);
        }
    }

    private static String buildBackupNotes(BackupTrigger trigger, String message, StringBuilder processOutput) {
        StringBuilder notes = new StringBuilder();
        notes.append(trigger.label()).append(" backup. ");
        if (message != null && !message.isBlank()) {
            notes.append(message.trim());
        }
        if (processOutput != null && processOutput.length() > 0) {
            notes.append(" Output: ").append(processOutput);
        }
        return notes.toString();
    }

    /**
     * Get the configured backup directory.
     */
    private static String getBackupDirectory() {
        String configDir = System.getProperty("app.backup.dir");
        if (configDir != null && !configDir.isEmpty()) {
            return configDir;
        }
        return BackupSettings.getBackupDirectory();
    }

    private static boolean isPostgresConfigured() {
        return Constants.DB_URL != null && Constants.DB_URL.startsWith("jdbc:postgresql:");
    }

    private static ProcessBuilder createRestoreProcessBuilder(
            String host, String port, String dbUser, String database, String backupFilePath) {
        String pgRestore = resolvePgToolPath("pg_restore");
        String psql      = resolvePgToolPath("psql");
        if (backupFilePath != null && backupFilePath.toLowerCase().endsWith(".sql")) {
            return new ProcessBuilder(psql,
                    "-h", host, "-p", port, "-U", dbUser, "-d", database, "-f", backupFilePath);
        }
        // Note: --exclude-table-data is a pg_dump flag, NOT a pg_restore flag.
        // pg_restore restores the full backup including license_info.
        return new ProcessBuilder(pgRestore,
                "-h", host, "-p", port, "-U", dbUser, "-d", database, "-c", "--if-exists", backupFilePath);
    }

    /**
     * Resolve the absolute path to a PostgreSQL client tool (pg_dump, pg_restore, psql).
     * Prefers the bundled binary co-located with pg_ctl, falls back to system PATH.
     */
    static String resolvePgToolPath(String toolName) {
        String exe = System.getProperty("os.name", "").toLowerCase().contains("win")
                     ? toolName + ".exe" : toolName;

        // Explicit override used by packaged installers, CI, and custom
        // PostgreSQL installations. This must work even when pg_ctl is not
        // present in the same directory (for example, client-only installs).
        String configuredBin = System.getProperty("credaerp.postgres.bin");
        if (configuredBin != null && !configuredBin.isBlank()) {
            java.nio.file.Path candidate = java.nio.file.Paths.get(configuredBin).resolve(exe);
            if (java.nio.file.Files.isExecutable(candidate)) {
                return candidate.toString();
            }
        }

        // Use the same pg_ctl directory that PostgresManager resolved
        java.nio.file.Path pgCtl = PostgresManager.findPgCtl();
        if (pgCtl != null) {
            java.nio.file.Path candidate = pgCtl.getParent().resolve(exe);
            if (java.nio.file.Files.isExecutable(candidate)) {
                return candidate.toString();
            }
        }

        // GUI apps on macOS don't inherit PATH, so check common install locations
        if (!System.getProperty("os.name", "").toLowerCase().contains("win")) {
            String[] commonPaths = {
                "/opt/homebrew/bin/" + exe,
                "/opt/homebrew/opt/postgresql/bin/" + exe,
                "/opt/homebrew/opt/postgresql@17/bin/" + exe,
                "/opt/homebrew/opt/postgresql@16/bin/" + exe,
                "/usr/local/bin/" + exe,
                "/usr/local/opt/postgresql/bin/" + exe,
                "/usr/local/opt/postgresql@17/bin/" + exe,
                "/usr/local/opt/postgresql@16/bin/" + exe,
                "/Library/PostgreSQL/17/bin/" + exe,
                "/Library/PostgreSQL/16/bin/" + exe,
                "/Library/PostgreSQL/15/bin/" + exe,
                "/Library/PostgreSQL/14/bin/" + exe,
                "/Applications/Postgres.app/Contents/Versions/latest/bin/" + exe,
                "/usr/bin/" + exe
            };
            for (String path : commonPaths) {
                if (new java.io.File(path).canExecute()) {
                    return path;
                }
            }
        }

        return toolName; // fall back to inherited PATH for developer installs
    }

    /**
     * Delete backup files older than specified days to manage disk space.
     */
    public static void cleanupOldBackups(int daysToKeep) {
        String backupDir = getBackupDirectory();
        File dir = new File(backupDir);
        if (!dir.exists() || !dir.isDirectory()) return;

        File[] files = dir.listFiles((d, name) -> name.startsWith("pos_backup_") && name.endsWith(".backup"));
        if (files == null) return;

        long cutoff = System.currentTimeMillis() - (daysToKeep * 24L * 60L * 60L * 1000L);
        int deletedCount = 0;
        for (File file : files) {
            if (file.lastModified() < cutoff) {
                if (file.delete()) {
                    deletedCount++;
                }
            }
        }
        if (deletedCount > 0) {
            logger.info("Cleaned up {} old backup files (Retention: {} days)", deletedCount, daysToKeep);
        }
    }
}
