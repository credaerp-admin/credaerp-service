package com.saitech.pos.service;

import com.saitech.pos.dto.einvoice.EInvoiceCancelRequest;
import com.saitech.pos.dto.einvoice.EInvoiceRequest;
import com.saitech.pos.dto.einvoice.EInvoiceResponse;
import com.saitech.pos.model.SaleInvoice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.UUID;

public class IRNApiService {
    private static final Logger logger = LoggerFactory.getLogger(IRNApiService.class);
    
    private String cachedToken = null;
    private LocalDateTime tokenExpiry = null;

    private void ensureAuth() {
        if (cachedToken == null || tokenExpiry == null || LocalDateTime.now().isAfter(tokenExpiry)) {
            logger.info("Authenticating with NIC API...");
            cachedToken = "MOCK_TOKEN_" + UUID.randomUUID().toString();
            tokenExpiry = LocalDateTime.now().plusHours(6);
        }
    }

    public EInvoiceResponse generateIRN(EInvoiceRequest request) {
        ensureAuth();
        logger.info("Sending IRN Request for Invoice: {} to NIC API", request.getDocDtls().getNo());
        
        try { Thread.sleep(1000); } catch (InterruptedException ignored) {}

        EInvoiceResponse response = new EInvoiceResponse();
        // Simulation logic
        if ("INVALID".equals(request.getDocDtls().getNo())) {
            response.setStatus("Failed");
            EInvoiceResponse.ErrorDetail error = new EInvoiceResponse.ErrorDetail();
            error.setErrorCode("2150");
            error.setErrorMessage("Invalid GSTIN or data");
            response.setErrorDetails(java.util.List.of(error));
        } else {
            response.setStatus("Success");
            response.setIrn(UUID.randomUUID().toString().replace("-", ""));
            response.setAckNo(123456789012345L);
            response.setAckDt(LocalDateTime.now().toString());
            response.setSignedQRCode("QR_" + response.getIrn());
            response.setSignedInvoice("INV_DATA_" + response.getIrn());
        }
        
        return response;
    }

    public boolean cancelIRN(EInvoiceCancelRequest request) {
        ensureAuth();
        logger.info("Sending IRN Cancel Request for IRN: {} to NIC API", request.getIrn());
        return true;
    }
}
