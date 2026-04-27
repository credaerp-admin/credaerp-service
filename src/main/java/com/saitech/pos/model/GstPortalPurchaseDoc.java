package com.saitech.pos.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class GstPortalPurchaseDoc {
    private long id;
    private int tenantId;
    private Integer batchId;
    private String taxPeriod;
    private String sourceType;
    private String portalSection;
    private String supplierGstin;
    private String supplierName;
    private String documentType;
    private String documentNumber;
    private LocalDate documentDate;
    private String posStateCode;
    private boolean reverseCharge;
    private BigDecimal taxableValue = BigDecimal.ZERO;
    private BigDecimal cgstAmount = BigDecimal.ZERO;
    private BigDecimal sgstAmount = BigDecimal.ZERO;
    private BigDecimal igstAmount = BigDecimal.ZERO;
    private BigDecimal cessAmount = BigDecimal.ZERO;
    private BigDecimal totalTax = BigDecimal.ZERO;
    private BigDecimal totalValue = BigDecimal.ZERO;
    private String itcAvailability;
    private String imsAction;
    private String rawPayload;
}
