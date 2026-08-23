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
        EXIT("Exit");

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

            ProcessBuilder pb = createRestoreProcessBuilder(host, port, dbUser, database, backupFilePath);

            pb.environment().put("PGPASSWORD", dbPassword);
            pb.redirectErrorStream(true);

            Process process = pb.start();
            int exitCode = process.waitFor();

            if (exitCode == 0) {
                logger.info("Database restored successfully from: {}", backupFilePath);
                return true;
            } else {
                logger.error("Database restore failed. Exit code: {}", exitCode);
                return false;
            }
        } catch (Exception e) {
            logger.error("Database restore failed", e);
            return false;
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
        // When restoring, skip license_info table data to avoid overwriting the current activation/license state
        return new ProcessBuilder(pgRestore,
                "-h", host, "-p", port, "-U", dbUser, "-d", database, "-c", "-v", "--exclude-table-data=license_info", backupFilePath);
    }

    /**
     * Resolve the absolute path to a PostgreSQL client tool (pg_dump, pg_restore, psql).
     * Prefers the bundled binary co-located with pg_ctl, falls back to system PATH.
     */
    private static String resolvePgToolPath(String toolName) {
        String exe = System.getProperty("os.name", "").toLowerCase().contains("win")
                     ? toolName + ".exe" : toolName;
        // Use the same pg_ctl directory that PostgresManager resolved
        java.nio.file.Path pgCtl = PostgresManager.findPgCtl();
        if (pgCtl != null) {
            java.nio.file.Path candidate = pgCtl.getParent().resolve(exe);
            if (java.nio.file.Files.isExecutable(candidate)) {
                return candidate.toString();
            }
        }
        return toolName; // fall back to system PATH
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
