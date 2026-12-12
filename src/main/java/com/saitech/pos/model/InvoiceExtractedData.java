package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class InvoiceExtractedData {
    private String vendorName;
    private String vendorGstin;
    private String vendorAddress;
    private String vendorPhone;
    private String invoiceNumber;
    private String invoiceDate; // e.g. "2026-06-15"
    private List<InvoiceLineItem> items = new ArrayList<>();
    
    private BigDecimal subTotal = BigDecimal.ZERO;
    private BigDecimal taxAmount = BigDecimal.ZERO;
    private BigDecimal otherCharges = BigDecimal.ZERO;
    private String otherChargesReason;
    private BigDecimal roundOff = BigDecimal.ZERO;
    private BigDecimal grandTotal = BigDecimal.ZERO;
    private String eWayBillNo;
    
    // Resolution status
    private String status = "REVIEW"; // READY, REVIEW, NEW_VENDOR
    private int matchedVendorId = 0; // ID of matched Vendor in DB (0 if unregistered)
    private String matchedVendorName;
    
    // File reference
    private String filePath;
    private String sourceDocumentHash;
    private String extractionEngine;
    private String extractedAt;
    private boolean isPdf = false;
    
    // Payment workflow
    private String paymentMode = "Cash";
    private String paymentStatus = "Paid"; // Defaulting to Paid as per existing behavior, user can change it
    private BigDecimal paidAmount = BigDecimal.ZERO;
    private int committedPurchaseId;
}
