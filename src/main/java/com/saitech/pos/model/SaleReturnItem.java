package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SaleReturnItem {
    private int id;
    private int returnId;
    private int salesItemId;
    private int itemId;
    private String itemName;
    private String batchNo;
    private int quantity;
    private int freeQuantity;
    private BigDecimal mrp;
    private BigDecimal price;            // Base price before tax
    private BigDecimal discountAmount;
    private BigDecimal taxableValue;
    private BigDecimal taxPercent;
    private BigDecimal taxAmount;
    private BigDecimal cgstAmount;
    private BigDecimal sgstAmount;
    private BigDecimal netAmount;
}