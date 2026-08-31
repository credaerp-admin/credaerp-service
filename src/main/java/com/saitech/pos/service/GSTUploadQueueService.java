package com.saitech.pos.service;

import com.saitech.pos.dao.GstUploadDAO;
import com.saitech.pos.model.GstReturnSnapshot;
import com.saitech.pos.model.GstUploadLog;
import com.saitech.pos.util.AppExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class GSTUploadQueueService {
    private static final Logger logger = LoggerFactory.getLogger(GSTUploadQueueService.class);
    private final GstUploadDAO gstUploadDAO = new GstUploadDAO();
    private final GSTUploadService uploadService = new GSTUploadService();
    private final GSTSnapshotService snapshotService = new GSTSnapshotService();

    public void startQueueProcessor() {
        AppExecutor.scheduleAtFixedRate(this::processPendingUploads, 1, 5, TimeUnit.MINUTES);
        logger.info("GST Upload Queue Processor started.");
    }

    public void processPendingUploads() {
        List<GstUploadLog> pending = gstUploadDAO.getPendingLogs();
        if (pending.isEmpty()) return;

        logger.info("Processing {} pending GST uploads", pending.size());
        for (GstUploadLog log : pending) {
            processUpload(log);
        }
    }

    public void processUpload(GstUploadLog log) {
        AppExecutor.execute(() -> {
            try {
                // 1. Get the JSON payload from snapshots
                Optional<GstReturnSnapshot> snap = snapshotService.getLatestSnapshot(log.getPeriod(), log.getType());
                if (snap.isEmpty()) {
                    gstUploadDAO.updateStatus(log.getId(), "FAILED", null, "{\"error\": \"SNAPSHOT_MISSING\"}");
                    return;
                }

                // 2. Call GSP API only if a production integration is configured.
                // Current default service returns a controlled failure instead of
                // simulating a fake GSTN upload.
                GSTUploadService.UploadResponse response = uploadService.uploadToGsp(log, snap.get().jsonData());

                // 3. Update Status
                if (response.success()) {
                    gstUploadDAO.updateStatus(log.getId(), response.status(), response.referenceId(), null);
                } else {
                    gstUploadDAO.incrementRetry(log.getId());
                    gstUploadDAO.updateStatus(log.getId(), "FAILED", null, response.errorJson());
                }
            } catch (Exception e) {
                logger.error("Failed to process GST upload for {}", log.getId(), e);
                gstUploadDAO.incrementRetry(log.getId());
            }
        });
    }

    public void checkStatus(GstUploadLog log) {
        if (log.getReferenceId() == null) return;
        
        AppExecutor.execute(() -> {
            GSTUploadService.UploadResponse response = uploadService.checkPortalStatus(log.getReferenceId());
            if (response.success() && "SUCCESS".equals(response.status())) {
                gstUploadDAO.updateStatus(log.getId(), "SUCCESS", log.getReferenceId(), null);
            } else if (!response.success()) {
                gstUploadDAO.updateStatus(log.getId(), "FAILED", log.getReferenceId(), response.errorJson());
            }
        });
    }
}
