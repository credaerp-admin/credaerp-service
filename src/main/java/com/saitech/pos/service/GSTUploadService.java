package com.saitech.pos.service;

import com.saitech.pos.dao.GstUploadDAO;
import com.saitech.pos.model.GstReturnSnapshot;
import com.saitech.pos.model.GstUploadLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

public class GSTUploadService {
    private static final Logger logger = LoggerFactory.getLogger(GSTUploadService.class);
    private final GstUploadDAO gstUploadDAO = new GstUploadDAO();

    public GstUploadLog initiateUpload(GstReturnSnapshot snapshot) {
        GstUploadLog log = GstUploadLog.builder()
                .gstin(snapshot.getGstin())
                .period(snapshot.getPeriod())
                .type(snapshot.getType())
                .status("PENDING")
                .build();
        gstUploadDAO.saveLog(log);
        return log;
    }

    /**
     * Mock GSP API Upload Call
     */
    public UploadResponse uploadToGsp(GstUploadLog log, String jsonData) {
        logger.info("Mocking GSP Upload for period: {}, type: {}", log.getPeriod(), log.getType());
        
        // Simulate network delay
        try { Thread.sleep(1000); } catch (InterruptedException ignored) {}

        // Simulation Logic: 90% success, 10% failure
        if (Math.random() > 0.1) {
            String referenceId = "GSP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            return new UploadResponse(true, "PROCESSING", referenceId, null);
        } else {
            return new UploadResponse(false, "FAILED", null, "{\"error\": \"GSP_AUTH_FAILED\", \"message\": \"Invalid GSP Credentials\"}");
        }
    }

    /**
     * Mock GSP API Status Check
     */
    public UploadResponse checkPortalStatus(String referenceId) {
        logger.info("Mocking GSP Status Check for Reference: {}", referenceId);
        
        // Simulation Logic: Always SUCCESS for mock after PROCESSING
        return new UploadResponse(true, "SUCCESS", referenceId, null);
    }

    public record UploadResponse(boolean success, String status, String referenceId, String errorJson) {}
}
