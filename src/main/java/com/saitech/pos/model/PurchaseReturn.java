package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PurchaseReturn {
    private int id;
    private String returnNo;
    private int purchaseId;
    private String purchaseInvoiceNo;
    private int vendorId;
    private String vendorName;
    private LocalDateTime returnDate;
    private BigDecimal totalAmount = BigDecimal.ZERO;
    private BigDecimal taxAmount = BigDecimal.ZERO;
    private BigDecimal cgstAmount = BigDecimal.ZERO;
    private BigDecimal sgstAmount = BigDecimal.ZERO;
    private BigDecimal igstAmount = BigDecimal.ZERO;
    private BigDecimal netAmount = BigDecimal.ZERO;
    private BigDecimal roundOff = BigDecimal.ZERO;
    private String documentType;
    private String issueType;
    private String claimStatus;
    private String reason;
    private int createdBy;
    private List<PurchaseReturnItem> items;
    private boolean updateInventory = true; // Default to true for physical returns
    private boolean financialImpactApplied;

    public boolean isDebitNote() {
        return "Debit Note".equalsIgnoreCase(documentType);
    }

    public String getLedgerImpactStatus() {
        if (!isDebitNote()) {
            return "Applied";
        }
        return financialImpactApplied ? "Applied" : "Pending";
    }
}
