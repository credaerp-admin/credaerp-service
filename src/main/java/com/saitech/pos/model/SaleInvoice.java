package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import com.saitech.pos.util.SalePaymentUtil;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SaleInvoice {
    private int id;
    private String invoiceNo;
    /** Idempotency key for an owner-converted retail assistant provisional bill. */
    private java.util.UUID assistantRequestId;
    /** Transient flag used to avoid repeating post-sale side effects on a retry. */
    private boolean idempotentReplay;
    private int customerId;
    private String customerName;
    private String customerPhone;
    private String customerAddress;
    private String customerGstin;
    private String documentType;
    private String supplyType;
    private String placeOfSupplyStateCode;
    private boolean reverseCharge;
    private String filingPeriod;
    private LocalDateTime invoiceDate;
    private BigDecimal totalAmount = BigDecimal.ZERO;        // Total MRP
    private BigDecimal discountAmount = BigDecimal.ZERO;     // Total discount
    private BigDecimal promoDiscountTotal = BigDecimal.ZERO; // Promotional scheme discount total (incl. freebie MRP value)
    private String appliedPromotionsSummary;                 // Comma-separated active schemes applied at billing
    private BigDecimal taxableAmount = BigDecimal.ZERO;      // Total item price after discount
    private BigDecimal cgstAmount = BigDecimal.ZERO;         // Total CGST (intra-state)
    private BigDecimal sgstAmount = BigDecimal.ZERO;         // Total SGST (intra-state)
    private BigDecimal igstAmount = BigDecimal.ZERO;         // Total IGST (inter-state)
    private BigDecimal taxAmount = BigDecimal.ZERO;          // Total tax (CGST + SGST + IGST)
    private BigDecimal netAmount = BigDecimal.ZERO;          // Final amount
    private BigDecimal roundOff = BigDecimal.ZERO;           // Round off amount
    private String paymentMode;
    private String paymentStatus;
    /** Snapshot of the POS document presentation mode used at checkout. */
    private String billingMode = "NORMAL";
    /** Snapshot of the customer channel used for historical retail analytics. */
    private String salesChannel;
    /** Contractual due date for an account-credit sale, when applicable. */
    private LocalDate creditDueDate;
    private String doctorName;
    private String status;
    private String notes;
    private String appliedCreditNoteNo;
    private BigDecimal appliedCreditAmount = BigDecimal.ZERO;
    private String reissuedCreditNoteNo;
    private BigDecimal reissuedCreditAmount = BigDecimal.ZERO;
    private int loyaltyPointsRedeemed;
    private BigDecimal loyaltyAmountRedeemed = BigDecimal.ZERO;
    private String advanceOrderNo;
    private BigDecimal appliedAdvanceAmount = BigDecimal.ZERO;
    private int createdBy;
    private String createdByUsername;
    private String createdAt;
    private List<SaleItem> items;
    private List<SalePayment> payments = new ArrayList<>();
    private BigDecimal paidAmount = BigDecimal.ZERO;
    private BigDecimal balanceAmount = BigDecimal.ZERO;
    /** Physical cash handed over; excludes the change returned to the customer. */
    private BigDecimal cashReceived = BigDecimal.ZERO;
    /** Change returned to the customer; never included in revenue or tender amount. */
    private BigDecimal changeDue = BigDecimal.ZERO;
    private int itemCount;

    // Integrated Payment Details
    private String transactionId;
    private String terminalId;
    private String referenceId;
    private String paymentResponse;
    private SaleReturn reissuedCreditNote;
    
    // Amendment Details (GSTR-1 B2BA support)
    private String originalInvoiceNo;
    private LocalDateTime originalInvoiceDate;
    private boolean amendment = false;

    public String getPaymentSummary() {
        return SalePaymentUtil.summarize(payments, paymentMode);
    }

    public BigDecimal getCreditPaymentAmount() {
        return SalePaymentUtil.amountForMode(payments, "Credit");
    }

    public BigDecimal getRoundOff() {
        return roundOff != null ? roundOff : BigDecimal.ZERO;
    }

    public void setRoundOff(BigDecimal roundOff) {
        this.roundOff = roundOff;
    }
    // E-Invoice & Transport Details (Phase 2)
    private String irn;
    private String ackNo;
    private LocalDateTime ackDate;
    private String signedQrCode;
    private String transporterId;
    private String transporterName;
    private String transporterGstin;
    private String vehicleNo;
    private String ewayBillNo;
    private BigDecimal distance;

    private String recipientEmail;
    private String recipientMobile;
    private LocalDateTime supplyDateTime;

    // E-Invoice Lifecycle
    private String irnStatus; // PENDING, SUCCESS, FAILED
    private String irnErrorMsg;
    private int irnRetryCount;
    private LocalDateTime lastRetryAt;
    
    private Integer exchangeLinkedInvoiceId;
    
    private boolean locked = false;

    // ── Schedule H / H1 / X Statutory Dispensing Fields ──────────────────────
    // Captured at point of sale for mandatory register population.
    // Rule 65-A (H1) and Rule 65 (X) of Drugs & Cosmetics Rules, 1945.
    private String rxNumber;                 // Prescription number
    private LocalDate prescriptionDate;      // Date on the prescription
    private String patientName;              // Legal name of patient
    private int    patientAge;               // Patient age (years)
    private String patientGender;            // M / F / Other
    private String doctorRegistrationNo;     // MCI / State Medical Council Reg No
    private String doctorAddress;            // Doctor's clinic/hospital address (required for X)
}
