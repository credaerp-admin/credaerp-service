package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PurchaseInvoice {
    private int id;
    private String invoiceNo;
    private String vendorInvoiceNo;
    private String vendorGstin;
    private int vendorId;
    private String vendorName;
    private LocalDate invoiceDate;
    private String placeOfSupplyStateCode;
    private boolean reverseCharge;
    private String filingPeriod;
    private BigDecimal totalAmount = BigDecimal.ZERO;
    private BigDecimal discountPercent = BigDecimal.ZERO;
    private BigDecimal discountAmount = BigDecimal.ZERO;
    private BigDecimal taxAmount = BigDecimal.ZERO;
    private BigDecimal cgstAmount = BigDecimal.ZERO;
    private BigDecimal sgstAmount = BigDecimal.ZERO;
    private BigDecimal igstAmount = BigDecimal.ZERO;
    private BigDecimal otherCharges = BigDecimal.ZERO;
    private String otherChargesReason;
    private BigDecimal netAmount = BigDecimal.ZERO;
    private BigDecimal roundOff = BigDecimal.ZERO;
    private String paymentMode;
    private String paymentStatus;
    private BigDecimal paidAmount = BigDecimal.ZERO;
    private BigDecimal balanceAmount = BigDecimal.ZERO;
    private String notes;
    /** Procurement planning reference used to compare an actual receipt with a PO. */
    private String purchaseOrderRef;
    private int createdBy;
    private String createdAt;
    private int itemCount;
    private String itcEligibility = "ELIGIBLE";
    private List<PurchaseItem> items;

    // Multi-vertical GST compliance fields
    private String vendorGstinAtEntry;        // Snapshot of vendor GSTIN at entry
    private String vendorTypeAtEntry;          // REGULAR, COMPOSITION, UNREGISTERED, SEZ
    private boolean gstApplicable = true;      // Master GST switch for this invoice
    private boolean rcmApplicable = false;     // Reverse Charge Mechanism
    private BigDecimal rcmTaxPayable = BigDecimal.ZERO;  // RCM tax payable (3B 3.1d)
    private boolean itcEligible = true;        // Derived ITC eligibility
    private String itcBlockedReason;           // Why ITC is blocked
    private String purchaseCategory;           // Category for RCM determination

    public BigDecimal getRoundOff() {
        return roundOff != null ? roundOff : BigDecimal.ZERO;
    }

    public void setRoundOff(BigDecimal roundOff) {
        this.roundOff = roundOff;
    }
}
