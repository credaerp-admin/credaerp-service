package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * A single line item within a DeliveryChallan.
 * Tracks dispatched quantity, invoiced quantity, and returned quantity
 * to allow partial settlement onto tax invoices.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeliveryChallanItem {

    private int id;
    private int challanId;
    private int itemId;
    private Integer variantId;

    private String itemName;
    private String variantName;
    private String barcode;
    private String hsnCode;

    @Builder.Default
    private BigDecimal qty = BigDecimal.ONE;

    @Builder.Default
    private String unitCode = "PCS";

    @Builder.Default
    private BigDecimal rate = BigDecimal.ZERO;

    @Builder.Default
    private BigDecimal amount = BigDecimal.ZERO;  // qty * rate

    @Builder.Default
    private BigDecimal taxPercent = BigDecimal.ZERO;

    @Builder.Default
    private BigDecimal invoicedQty = BigDecimal.ZERO;

    @Builder.Default
    private BigDecimal returnedQty = BigDecimal.ZERO;

    private int sortOrder;

    /** Remaining quantity not yet invoiced or returned */
    public BigDecimal getPendingQty() {
        return qty.subtract(invoicedQty).subtract(returnedQty).max(BigDecimal.ZERO);
    }
}
