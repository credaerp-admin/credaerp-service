package com.saitech.pos.service;

import com.saitech.pos.util.Constants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class BackupService {
    private static final Logger logger = LoggerFactory.getLogger(BackupService.class);
    private static final DateTimeFormatter FILE_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    public void runAutoBackup() {
        String backupDir = Constants.getAppHome() + File.separator + "backups";
        File dir = new File(backupDir);
        if (!dir.exists()) dir.mkdirs();

        String fileName = "arogyapos_backup_" + LocalDateTime.now().format(FILE_DATE_FORMAT) + ".sql";
        File backupFile = new File(dir, fileName);

        // This assumes PostgreSQL. For H2/SQLite, different commands would be used.
        // We use ProcessBuilder to call pg_dump.
        try {
            ProcessBuilder pb = new ProcessBuilder(
                "pg_dump",
                "-h", "localhost",
                "-U", "postgres",
                "-F", "p",
                "-f", backupFile.getAbsolutePath(),
                "pos_db"
            );
            // Assuming no password or PGPASSWORD env var is set. 
            // In a real desktop app, we might use a dedicated backup tool or H2's BACKUP command.
            pb.environment().put("PGPASSWORD", "postgres"); // Default for dev, usually configured in app
            
            Process process = pb.start();
            int exitCode = process.waitFor();
            
            if (exitCode == 0) {
                logger.info("Auto-backup successful: {}", backupFile.getAbsolutePath());
                cleanupOldBackups(dir, 7); // Keep last 7 days
            } else {
                logger.error("Auto-backup failed with exit code {}", exitCode);
            }
        } catch (IOException | InterruptedException e) {
            logger.error("Error during auto-backup", e);
        }
    }

    private void cleanupOldBackups(File dir, int keepDays) {
        File[] files = dir.listFiles((d, name) -> name.startsWith("arogyapos_backup_"));
        if (files == null) return;
        
        long cutoff = System.currentTimeMillis() - (keepDays * 24 * 60 * 60 * 1000L);
        for (File f : files) {
            if (f.lastModified() < cutoff) {
                f.delete();
            }
        }
    }
}
