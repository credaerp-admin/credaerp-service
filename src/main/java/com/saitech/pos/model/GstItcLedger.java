package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class GstItcLedger {
    private long id;
    private int tenantId = 1;
    private int purchaseInvoiceId;
    private Integer purchaseItemId;
    private String taxPeriod; // YYYY-MM
    private String itcEligibility = "ELIGIBLE"; // ELIGIBLE, INELIGIBLE, BLOCKED, REVERSED
    private BigDecimal taxableValue = BigDecimal.ZERO;
    private BigDecimal cgstAmount = BigDecimal.ZERO;
    private BigDecimal sgstAmount = BigDecimal.ZERO;
    private BigDecimal igstAmount = BigDecimal.ZERO;
    private BigDecimal cessAmount = BigDecimal.ZERO;
    private BigDecimal taxAmount = BigDecimal.ZERO;
    private String sourceType = "BOOKS";
    private LocalDateTime createdAt;
}
