package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SaleItem {
    private int id;
    private int salesId;
    private int itemId;
    private String itemName;
    private String genericName;
    private String batchNo;
    private String hsnCode;
    private LocalDate expiryDate;
    private int quantity;
    private int freeQuantity;            // Bonus/Promotional quantity (reduces stock but doesn't affect bill)
    private BigDecimal mrp;              // MRP (includes tax)
    private BigDecimal itemPrice;        // Base price before tax
    private BigDecimal discountPercent;  // Discount percentage on MRP
    private BigDecimal discountAmount;   // Calculated discount amount
    private BigDecimal taxableValue;     // Item price after discount
    private BigDecimal taxPercent;       // Tax percentage (e.g., 12%)
    private BigDecimal cgstAmount;       // CGST amount
    private BigDecimal sgstAmount;       // SGST amount
    private BigDecimal taxAmount;        // Total tax (CGST + SGST)
    private BigDecimal netAmount;        // Final amount = Item Price + CGST + SGST
    private BigDecimal purchaseRate;      // Your cost price
    private int availableQuantity;       // Sellable quantity in the selected batch at add time
}
