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
    private int vendorId;
    private String vendorName;
    private LocalDate invoiceDate;
    private BigDecimal totalAmount;
    private BigDecimal discountPercent;
    private BigDecimal discountAmount;
    private BigDecimal taxAmount;
    private BigDecimal netAmount;
    private String paymentMode;
    private String paymentStatus;
    private BigDecimal paidAmount;
    private BigDecimal balanceAmount;
    private String notes;
    private int createdBy;
    private String createdAt;
    private List<PurchaseItem> items;
}