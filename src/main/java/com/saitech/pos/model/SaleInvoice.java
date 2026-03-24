package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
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
    private int customerId;
    private String customerName;
    private String customerPhone;
    private LocalDateTime invoiceDate;
    private BigDecimal totalAmount;        // Total MRP
    private BigDecimal discountAmount;     // Total discount
    private BigDecimal taxableAmount;      // Total item price after discount
    private BigDecimal cgstAmount;         // Total CGST
    private BigDecimal sgstAmount;         // Total SGST
    private BigDecimal taxAmount;          // Total tax (CGST + SGST)
    private BigDecimal netAmount;          // Final amount
    private String paymentMode;
    private String paymentStatus;
    private String doctorName;
    private String status;
    private String notes;
    private String appliedCreditNoteNo;
    private BigDecimal appliedCreditAmount;
    private String reissuedCreditNoteNo;
    private BigDecimal reissuedCreditAmount;
    private int loyaltyPointsRedeemed;
    private BigDecimal loyaltyAmountRedeemed;
    private int createdBy;
    private String createdByUsername;
    private String createdAt;
    private List<SaleItem> items;
    private List<SalePayment> payments = new ArrayList<>();
    private BigDecimal paidAmount;
    private BigDecimal balanceAmount;

    // Integrated Payment Details
    private String transactionId;
    private String terminalId;
    private String paymentResponse;
    private SaleReturn reissuedCreditNote;

    public String getPaymentSummary() {
        return SalePaymentUtil.summarize(payments, paymentMode);
    }

    public BigDecimal getCreditPaymentAmount() {
        return SalePaymentUtil.amountForMode(payments, "Credit");
    }
}
