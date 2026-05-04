package com.saitech.pos.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DashboardSummary {
    @Builder.Default
    private BigDecimal totalSales = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal totalPurchase = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal outputTax = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal itcAvailable = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal itcReversed = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal openingItc = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal netPayable = BigDecimal.ZERO;
    private String arn;

    @Builder.Default
    private BigDecimal igstTotal = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal cgstTotal = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal sgstTotal = BigDecimal.ZERO;
}
