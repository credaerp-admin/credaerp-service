package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PurchaseItem {
    private int id;
    private int purchaseId;
    private int itemId;
    private String itemName;
    private String genericName;
    private String batchNo;
    private LocalDate expiryDate;
    private int quantity;
    private int looseQuantity;
    private int freeQuantity;
    private BigDecimal purchaseRate;
    private BigDecimal mrp;
    private BigDecimal discountPercent;
    private BigDecimal discountAmount;
    private BigDecimal taxPercent;
    private BigDecimal cgstAmount;
    private BigDecimal sgstAmount;
    private BigDecimal taxAmount;
    private BigDecimal netAmount;
    private BigDecimal landedCost;
    private int adjustedQuantity;
    private int availableQuantity;
    private int eligibleFreeQty;
    private int physicalStock;
}
