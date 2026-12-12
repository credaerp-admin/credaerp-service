package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Immutable-at-upload snapshot of one retail item entered by an assistant.
 *
 * <p>The price fields are intentionally copied into the provisional bill. The
 * catalog may change before the owner converts the bill, so conversion must
 * revalidate the current item while retaining what the assistant saw.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RetailAssistantBillLine {
    private long itemId;
    private Integer variantId;
    private String barcode;
    private String itemName;
    private BigDecimal quantity;
    private BigDecimal mrp;
    private BigDecimal enteredSalePrice;
    private BigDecimal discountPercent;
    private BigDecimal discountAmount;
    private BigDecimal netAmount;
}
