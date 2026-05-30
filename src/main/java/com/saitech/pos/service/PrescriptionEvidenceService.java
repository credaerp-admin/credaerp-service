package com.saitech.pos.service;

import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.util.HexFormat;

/**
 * Stores immutable prescription evidence metadata for Schedule H1/X dispensing.
 * The binary object itself remains in the configured evidence store; PostgreSQL
 * holds the SHA-256 and retention metadata used by DB sale/register triggers.
 */
public class PrescriptionEvidenceService {

    public String attachPrescription(SaleInvoice invoice, String scheduleCode, Path evidenceFile,
                                     String storageUri, String mimeType) {
        if (invoice == null || evidenceFile == null) {
            throw new IllegalArgumentException("invoice and evidenceFile are required");
        }
        try {
            String sha256 = sha256(evidenceFile);
            long fileSize = Files.size(evidenceFile);
            String effectiveUri = storageUri != null && !storageUri.isBlank()
                    ? storageUri
                    : evidenceFile.toAbsolutePath().toString();
            insertEvidence(invoice, scheduleCode, effectiveUri, sha256, mimeType, fileSize);
            return sha256;
        } catch (Exception e) {
            throw new RuntimeException("Prescription evidence attachment failed", e);
        }
    }

    private void insertEvidence(SaleInvoice invoice, String scheduleCode, String storageUri,
                                String sha256, String mimeType, long fileSize) throws Exception {
        String sql = """
                INSERT INTO prescription_attachment
                    (tenant_id, sales_invoice_id, customer_id, doctor_name, doctor_reg_no,
                     patient_name, patient_address, rx_number, prescription_date, schedule_code,
                     storage_uri, file_sha256, mime_type, file_size_bytes, retained_until, created_by)
                VALUES (?, NULL, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, schedule_code, rx_number, file_sha256) DO NOTHING
                """;
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            if (invoice.getCustomerId() > 0) {
                ps.setInt(2, invoice.getCustomerId());
            } else {
                ps.setNull(2, java.sql.Types.INTEGER);
            }
            ps.setString(3, invoice.getDoctorName());
            ps.setString(4, invoice.getDoctorRegistrationNo());
            ps.setString(5, firstNonBlank(invoice.getPatientName(), invoice.getCustomerName()));
            ps.setString(6, invoice.getCustomerAddress());
            ps.setString(7, invoice.getRxNumber());
            ps.setDate(8, Date.valueOf(invoice.getPrescriptionDate()));
            ps.setString(9, scheduleCode);
            ps.setString(10, storageUri);
            ps.setString(11, sha256);
            ps.setString(12, mimeType);
            ps.setLong(13, fileSize);
            ps.setDate(14, Date.valueOf(retainedUntil(scheduleCode)));
            Integer userId = currentUserId();
            if (userId != null) {
                ps.setInt(15, userId);
            } else {
                ps.setNull(15, java.sql.Types.INTEGER);
            }
            ps.executeUpdate();
        }
    }

    private String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private LocalDate retainedUntil(String scheduleCode) {
        return LocalDate.now().plusYears("X".equalsIgnoreCase(scheduleCode) ? 5 : 3);
    }

    private Integer currentUserId() {
        if (SessionManager.getCurrentUser() != null && SessionManager.getCurrentUser().getId() > 0) {
            return SessionManager.getCurrentUser().getId();
        }
        return null;
    }

    private String firstNonBlank(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }
}
