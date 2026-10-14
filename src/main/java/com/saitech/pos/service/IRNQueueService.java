package com.saitech.pos.service;

import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class IRNQueueService {
    private static final Logger logger = LoggerFactory.getLogger(IRNQueueService.class);
    private final SaleDAO saleDAO = new SaleDAO();
    private final EInvoiceJsonBuilderService jsonBuilder = new EInvoiceJsonBuilderService();
    private final IRNApiService apiService = new IRNApiService();
    private final EInvoiceValidationService validationService = new EInvoiceValidationService();
    private final com.saitech.pos.dao.EInvoiceAuditDAO auditDAO = new com.saitech.pos.dao.EInvoiceAuditDAO();

    private record PendingInvoice(int tenantId, SaleInvoice invoice) {}

    public void startQueueProcessor() {
        AppExecutor.execute(() -> {
            while (true) {
                try {
                    processPendingInvoices();
                    // Sleep for 5 minutes before next check
                    Thread.sleep(300000);
                } catch (InterruptedException e) {
                    logger.info("IRN Queue processor interrupted.");
                    break;
                } catch (Exception e) {
                    logger.error("Error in IRN Queue processor", e);
                }
            }
        });
    }

    public void processPendingInvoices() {
        if (!com.saitech.pos.util.LicenseManager.hasFeature(
                com.saitech.pos.model.LicenseFeature.E_INVOICE)) {
            logger.warn("Skipping IRN queue because E-Invoicing is not enabled for the current license.");
            return;
        }
        List<PendingInvoice> pending = getPendingInvoices();
        if (pending.isEmpty()) return;

        logger.info("Processing {} pending E-Invoices...", pending.size());
        for (PendingInvoice pendingInvoice : pending) {
            TenantContext.runWithTenant(pendingInvoice.tenantId(), () -> processInvoice(pendingInvoice.invoice()));
        }
    }

    public void processInvoice(SaleInvoice invoice) {
        if (invoice.getIrn() != null && !invoice.getIrn().isBlank()) {
            logger.warn("IRN already exists for invoice: {}. Skipping.", invoice.getInvoiceNo());
            return;
        }

        // 1. Pre-IRN Validation
        EInvoiceValidationService.ValidationResult valResult = validationService.validate(invoice);
        if (!valResult.isValid()) {
            String errorMsg = String.join(", ", valResult.getErrors());
            updateInvoiceFailure(invoice.getId(), "Validation Failed: " + errorMsg);
            return;
        }

        com.saitech.pos.model.EInvoiceAuditLog auditLog = com.saitech.pos.model.EInvoiceAuditLog.builder()
                .invoiceId(invoice.getId())
                .tenantId(TenantContext.getCurrentTenantId())
                .status("PROCESSING")
                .build();

        try {
            // 2. Build Request DTO
            com.saitech.pos.dto.einvoice.EInvoiceRequest request = jsonBuilder.buildEInvoiceRequest(invoice);
            auditLog.setRequestJson(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(request));
            
            // 3. Call API
            com.saitech.pos.dto.einvoice.EInvoiceResponse response = apiService.generateIRN(request);
            auditLog.setResponseJson(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(response));
            
            if ("Success".equals(response.getStatus())) {
                auditLog.setStatus("SUCCESS");
                updateInvoiceSuccess(invoice.getId(), response);
            } else {
                auditLog.setStatus("FAILED");
                String errorCode = response.getErrorDetails() != null && !response.getErrorDetails().isEmpty() 
                    ? response.getErrorDetails().get(0).getErrorCode() : "";
                String errorMsg = response.getErrorDetails() != null && !response.getErrorDetails().isEmpty() 
                    ? response.getErrorDetails().get(0).getErrorMessage() : "Unknown NIC error";
                
                // NIC code mapping
                String actionableMsg = mapNicError(errorCode, errorMsg);
                auditLog.setErrorMessage(actionableMsg);
                updateInvoiceFailure(invoice.getId(), actionableMsg);
            }
        } catch (Exception e) {
            logger.error("Failed to process IRN for invoice: {}", invoice.getInvoiceNo(), e);
            auditLog.setStatus("FAILED");
            auditLog.setErrorMessage(e.getMessage());
            updateInvoiceFailure(invoice.getId(), e.getMessage());
        } finally {
            auditDAO.log(auditLog);
        }
    }

    private String mapNicError(String code, String msg) {
        if ("2150".equals(code)) return "Invalid GSTIN format. Please check Buyer GSTIN.";
        if (msg != null && msg.contains("Duplicate")) return "IRN already generated for this invoice (Duplicate).";
        return msg;
    }

    private List<PendingInvoice> getPendingInvoices() {
        List<PendingInvoice> list = new ArrayList<>();
        String sql = "SELECT id, tenant_id FROM sales_invoice " +
                     "WHERE irn_status IN ('PENDING', 'FAILED') AND irn_retry_count < 5 " +
                     "ORDER BY created_at ASC LIMIT 10";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int id = rs.getInt("id");
                int tenantId = rs.getInt("tenant_id");
                
                // Set tenant context for this specific invoice lookup using ScopedValue
                TenantContext.runWithTenant(tenantId, () -> {
                    try {
                        // H4 Audit Fix: Reuse the existing connection 'conn' instead of opening a new one
                        SaleInvoice inv = saleDAO.getInvoiceById(conn, id);
                        if (inv != null) list.add(new PendingInvoice(tenantId, inv));
                    } catch (SQLException e) {
                        logger.error("Failed to fetch invoice {} for tenant {}", id, tenantId, e);
                    }
                });
            }
        } catch (SQLException e) {
            logger.error("Error fetching pending invoices", e);
        }
        return list;
    }

    private void updateInvoiceSuccess(int id, com.saitech.pos.dto.einvoice.EInvoiceResponse res) {
        String sql = "UPDATE sales_invoice SET irn = ?, ack_no = ?, ack_date = ?, signed_qr_code = ?, " +
                     "irn_status = 'SUCCESS', irn_error_msg = NULL, last_retry_at = CURRENT_TIMESTAMP " +
                     "WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, res.getIrn());
            ps.setLong(2, res.getAckNo());
            // NIC returns date as String "2026-04-27 14:23:10"
            ps.setTimestamp(3, Timestamp.valueOf(res.getAckDt().replace("T", " ")));
            ps.setString(4, res.getSignedQRCode());
            ps.setInt(5, id);
            ps.setInt(6, TenantContext.getCurrentTenantId());
            int updated = ps.executeUpdate();
            if (updated != 1) {
                logger.warn("IRN success update affected {} rows for invoice {} tenant {}",
                        updated, id, TenantContext.getCurrentTenantId());
            }
        } catch (SQLException e) {
            logger.error("Error updating invoice success status", e);
        }
    }

    private void updateInvoiceFailure(int id, String error) {
        String sql = "UPDATE sales_invoice SET irn_status = 'FAILED', irn_error_msg = ?, " +
                     "irn_retry_count = irn_retry_count + 1, last_retry_at = CURRENT_TIMESTAMP " +
                     "WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, error);
            ps.setInt(2, id);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            int updated = ps.executeUpdate();
            if (updated != 1) {
                logger.warn("IRN failure update affected {} rows for invoice {} tenant {}",
                        updated, id, TenantContext.getCurrentTenantId());
            }
        } catch (SQLException e) {
            logger.error("Error updating invoice failure status", e);
        }
    }
}
