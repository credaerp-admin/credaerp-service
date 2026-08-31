package com.saitech.pos.service;

import com.saitech.pos.dao.GstUploadDAO;
import com.saitech.pos.model.GstReturnSnapshot;
import com.saitech.pos.model.GstUploadLog;
import com.saitech.pos.util.GstPortalJsonValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GSTUploadService {
    private static final Logger logger = LoggerFactory.getLogger(GSTUploadService.class);
    private final GstUploadDAO gstUploadDAO = new GstUploadDAO();

    public GstUploadLog initiateUpload(GstReturnSnapshot snapshot) {
        GstUploadLog log = GstUploadLog.builder()
                .gstin(snapshot.gstin())
                .period(snapshot.period())
                .type(snapshot.type())
                .status("PENDING")
                .build();
        gstUploadDAO.saveLog(log);
        return log;
    }

    /**
     * Direct GSTN/GSP filing is intentionally disabled until a production GST
     * Suvidha Provider integration, credentials, signing flow, and GSTN sandbox
     * certification are configured. The application currently supports validated
     * JSON export plus manual GST portal upload/ARN logging.
     */
    public UploadResponse uploadToGsp(GstUploadLog log, String jsonData) {
        try {
            GstPortalJsonValidator.requireUploadReady(log.getType(), jsonData);
        } catch (RuntimeException e) {
            return new UploadResponse(false, "FAILED", null,
                    "{\"error\":\"GST_JSON_NOT_UPLOAD_READY\",\"message\":\"" + escapeJson(e.getMessage()) + "\"}");
        }
        logger.warn("Direct GSTN/GSP upload requested for {} {}, but no production GSP integration is configured.",
                log.getType(), log.getPeriod());
        return new UploadResponse(false, "FAILED", null,
                "{\"error\":\"GSP_NOT_CONFIGURED\",\"message\":\"Direct GST portal filing is not configured. Export validated JSON and upload manually on the GST portal, then log ARN.\"}");
    }

    /**
     * Direct status polling is unavailable without a production GSP integration.
     */
    public UploadResponse checkPortalStatus(String referenceId) {
        logger.warn("Direct GSTN/GSP status check requested for {}, but no production GSP integration is configured.", referenceId);
        return new UploadResponse(false, "FAILED", referenceId,
                "{\"error\":\"GSP_NOT_CONFIGURED\",\"message\":\"Check filing status directly on the GST portal.\"}");
    }

    private String escapeJson(String raw) {
        if (raw == null) return "";
        return raw.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public record UploadResponse(boolean success, String status, String referenceId, String errorJson) {}
}
