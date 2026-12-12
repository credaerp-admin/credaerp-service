package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QuotationItem {
    private int id;
    private int quotationId;
    private int itemId;
    private Integer variantId;
    private String itemName;
    private String barcode;
    private String sku;
    private String hsnCode;
    @Builder.Default
    private int quantity = 1;
    @Builder.Default
    private BigDecimal mrp = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal rate = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal discountPercent = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal discountAmount = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal taxableValue = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal taxPercent = BigDecimal.ZERO;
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
    private int tenantId;
    private LocalDateTime createdAt;
}
