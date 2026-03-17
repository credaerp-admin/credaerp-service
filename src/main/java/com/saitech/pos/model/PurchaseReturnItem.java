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
    private BigDecimal rate;
    private BigDecimal taxAmount;
    private BigDecimal netAmount;
}
