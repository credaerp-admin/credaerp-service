package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PurchaseReturnItem {
    private int id;
    private int returnId;
    private int purchaseItemId;
    private int itemId;
    private String itemName;
    private String batchNo;
    private int quantity;
    private int looseQuantity;
    private int freeQuantity;
    private BigDecimal unitRatio = BigDecimal.ONE;
    private BigDecimal rate = BigDecimal.ZERO;
    private BigDecimal discountAmount = BigDecimal.ZERO;
    private BigDecimal taxableValue = BigDecimal.ZERO;
    private BigDecimal taxAmount = BigDecimal.ZERO;
    private BigDecimal netAmount = BigDecimal.ZERO;

    public int getTotalPieces() {
        BigDecimal ratio = unitRatio != null ? unitRatio : BigDecimal.ONE;
        return (int) ((quantity + freeQuantity) * ratio.doubleValue() + looseQuantity);
    }
}
