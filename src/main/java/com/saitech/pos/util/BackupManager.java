package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Database backup utility using pg_dump for automated/manual backups.
 * Logs backup history to the backup_history table.
 */
public class BackupManager {
    private static final Logger logger = LoggerFactory.getLogger(BackupManager.class);

    /**
     * Perform a full database backup using pg_dump.
     *
     * @return the backup file path if successful, null otherwise
     */
    public static String performBackup() {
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

            // Build pg_dump command
            String dbUrl = Constants.DB_URL;
            String dbUser = Constants.DB_USER;
            String dbPassword = Constants.DB_PASSWORD;

            // Extract host, port, database from JDBC URL
            // Format: jdbc:postgresql://localhost:5432/pos_db
            String[] urlParts = dbUrl.replace("jdbc:postgresql://", "").split("[:/]");
            String host = urlParts.length > 0 ? urlParts[0] : "localhost";
            String port = urlParts.length > 1 ? urlParts[1] : "5432";
            String database = urlParts.length > 2 ? urlParts[2] : "pos_db";

            ProcessBuilder pb = new ProcessBuilder(
                    "pg_dump",
                    "-h", host,
                    "-p", port,
                    "-U", dbUser,
                    "-F", "c", // custom format (compressed)
                    "-b",      // include blobs
                    "-v",      // verbose
                    "-f", backupFile,
                    database
            );

            // Set PGPASSWORD environment variable for non-interactive authentication
            pb.environment().put("PGPASSWORD", dbPassword);
            pb.redirectErrorStream(true);

            Process process = pb.start();
            
            // Read output
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                }
            }

            int exitCode = process.waitFor();

            if (exitCode == 0) {
                File backup = new File(backupFile);
                long fileSize = backup.length();
                logBackupHistory(backupFile, fileSize, "SUCCESS", "Full backup completed");
                logger.info("Database backup completed successfully: {} ({}KB)", backupFile, fileSize / 1024);
                return backupFile;
            } else {
                logBackupHistory(backupFile, 0, "FAILED", "pg_dump exit code: " + exitCode);
                logger.error("Database backup failed. Exit code: {}. Output: {}", exitCode, output.toString());
                return null;
            }
        } catch (Exception e) {
            logBackupHistory(backupFile, 0, "FAILED", e.getMessage());
            logger.error("Database backup failed", e);
            return null;
        }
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

            String[] urlParts = dbUrl.replace("jdbc:postgresql://", "").split("[:/]");
            String host = urlParts.length > 0 ? urlParts[0] : "localhost";
            String port = urlParts.length > 1 ? urlParts[1] : "5432";
            String database = urlParts.length > 2 ? urlParts[2] : "pos_db";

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
        String sql = "INSERT INTO backup_history (backup_type, backup_path, file_size, status, created_by, notes) " +
                "VALUES ('FULL', ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, backupPath);
            ps.setLong(2, fileSize);
            ps.setString(3, status);
            ps.setObject(4, SessionManager.getCurrentUser() != null ?
                    SessionManager.getCurrentUser().getId() : null);
            ps.setString(5, notes);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error logging backup history", e);
        }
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

    private static ProcessBuilder createRestoreProcessBuilder(String host, String port, String dbUser, String database, String backupFilePath) {
        if (backupFilePath != null && backupFilePath.toLowerCase().endsWith(".sql")) {
            return new ProcessBuilder(
                    "psql",
                    "-h", host,
                    "-p", port,
                    "-U", dbUser,
                    "-d", database,
                    "-f", backupFilePath
            );
        }

        return new ProcessBuilder(
                "pg_restore",
                "-h", host,
                "-p", port,
                "-U", dbUser,
                "-d", database,
                "-c",
                "-v",
                backupFilePath
        );
    }
}
