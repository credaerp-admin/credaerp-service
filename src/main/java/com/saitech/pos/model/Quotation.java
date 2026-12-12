package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Quotation {
    private int id;
    private String quotationNo;
    @Builder.Default
    private String quotationType = "QUOTATION"; // "QUOTATION" or "PROFORMA"
    private int customerId;
    private String customerName;
    private String customerPhone;
    private String customerAddress;
    private String customerGstin;
    @Builder.Default
    private LocalDateTime quotationDate = LocalDateTime.now();
    private LocalDate validUntilDate;
    @Builder.Default
    private BigDecimal totalAmount = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal discountAmount = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal taxableAmount = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal cgstAmount = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal sgstAmount = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal igstAmount = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal taxAmount = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal netAmount = BigDecimal.ZERO;
    @Builder.Default
    private String status = "ACTIVE"; // ACTIVE, CONVERTED, EXPIRED, CANCELLED
    private Integer convertedSalesInvoiceId;
    private String notes;
    private int createdBy;
    private int tenantId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @Builder.Default
    private List<QuotationItem> items = new ArrayList<>();
}
