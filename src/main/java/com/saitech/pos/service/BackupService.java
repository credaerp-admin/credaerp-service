package com.saitech.pos.service;

import com.saitech.pos.util.BackupManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Legacy BackupService wrapper that has been modernized to safely delegate
 * all automated backup operations to BackupManager.
 * This completely resolves security vulnerability Gap G2 (plain-text hardcoded passwords)
 * and format vulnerability Gap G4 (plain-text dumps replaced with compressed custom binary format).
 */
public class BackupService {
    private static final Logger logger = LoggerFactory.getLogger(BackupService.class);

    /**
     * Modernized entry point for scheduled auto-backup. Delegates directly to BackupManager.
     */
    public void runAutoBackup() {
        logger.info("Auto-backup triggered via legacy service class. Delegating to secure BackupManager...");
        String backupFile = BackupManager.performBackup(BackupManager.BackupTrigger.SCHEDULED);
        if (backupFile != null) {
            logger.info("Secure auto-backup completed successfully. Archive path: {}", backupFile);
        } else {
            logger.error("Secure auto-backup failed. Check system logs for pg_dump execution details.");
        }
    }
}
