package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class InvoiceLineItem {
    private String itemName;
    private String hsnCode;
    private String batchNo;
    private String expiryDate; // e.g., "12/28", "2028-12-31"
    private int quantity = 0;
    private int freeQuantity = 0;
    private BigDecimal ptr = BigDecimal.ZERO; // Price to Retailer (gross ex-GST rate before discount)
    private BigDecimal purchaseRate = BigDecimal.ZERO; // Taxable purchase rate after trade discount
    private BigDecimal mrp = BigDecimal.ZERO;
    private BigDecimal discountPercent = BigDecimal.ZERO;
    private BigDecimal taxPercent = BigDecimal.ZERO; // CGST + SGST or IGST
    private BigDecimal cgstPercent = BigDecimal.ZERO;
    private BigDecimal sgstPercent = BigDecimal.ZERO;
    private BigDecimal igstPercent = BigDecimal.ZERO;
    private BigDecimal cessPercent = BigDecimal.ZERO;
    private transient BigDecimal effectivePackSize = BigDecimal.ONE;
    
    // Status of matching
    private String status = "NEW"; // MATCHED, FUZZY, NEW, UNRESOLVED
    private int matchedItemId = 0; // ID of the matched Item in database
    private String matchedItemName; // Name of the matched Item in database
}
