package com.saitech.pos.service;

import com.saitech.pos.dao.SmartProcurementDraftDAO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.Set;
import java.nio.file.attribute.PosixFilePermission;

/** Retains committed evidence and bounds storage for discarded procurement drafts. */
public final class SmartProcurementEvidenceService {
    private static final Logger logger = LoggerFactory.getLogger(SmartProcurementEvidenceService.class);
    private static final int DEFAULT_DISCARDED_RETENTION_DAYS = 30;
    private SmartProcurementEvidenceService() {}

    public static int discardedRetentionDays() {
        try {
            return Math.max(1, Integer.parseInt(System.getProperty(
                    "procurement.evidence.discarded.retention.days",
                    String.valueOf(DEFAULT_DISCARDED_RETENTION_DAYS))));
        } catch (NumberFormatException e) {
            return DEFAULT_DISCARDED_RETENTION_DAYS;
        }
    }

    public static Path evidenceDirectory() {
        String configured = System.getProperty("procurement.evidence.dir");
        if (configured == null || configured.isBlank()) configured = System.getenv("PROCUREMENT_EVIDENCE_DIR");
        if (configured == null || configured.isBlank()) {
            configured = Paths.get(System.getProperty("user.home"), "CredaERP", "procurement-evidence").toString();
        }
        return Path.of(configured).toAbsolutePath().normalize();
    }

    public static Path store(UUID draftId, String suffix, byte[] content) throws java.io.IOException {
        Path directory = evidenceDirectory();
        Files.createDirectories(directory);
        restrictPermissions(directory, Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE));
        Path evidence = directory.resolve(draftId + suffix).normalize();
        if (!evidence.getParent().equals(directory)) throw new java.io.IOException("Invalid evidence path");
        Files.write(evidence, content);
        restrictPermissions(evidence, Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
        return evidence;
    }

    private static void restrictPermissions(Path path, Set<PosixFilePermission> permissions) {
        try { Files.setPosixFilePermissions(path, permissions); }
        catch (UnsupportedOperationException | java.io.IOException ignored) { }
    }

    public static void enforceDiscardedRetention() {
        SmartProcurementDraftDAO dao = new SmartProcurementDraftDAO();
        LocalDateTime cutoff = LocalDateTime.now().minusDays(discardedRetentionDays());
        for (SmartProcurementDraftDAO.EvidenceRecord record : dao.findDiscardedEvidenceBefore(cutoff)) {
            try {
                Path evidence = Path.of(record.sourceStoragePath()).toAbsolutePath().normalize();
                Path root = evidenceDirectory();
                if (evidence.startsWith(root)) Files.deleteIfExists(evidence);
                else logger.warn("Skipping procurement evidence outside managed directory: {}", evidence);
                dao.clearSourceStoragePath(record.id());
            } catch (Exception e) {
                logger.warn("Could not enforce discarded procurement evidence retention for {}: {}",
                        record.id(), e.getMessage());
            }
        }
    }
}
