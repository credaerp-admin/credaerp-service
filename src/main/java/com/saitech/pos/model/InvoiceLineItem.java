package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class InvoiceLineItem {
    private String itemName;
    private String barcode;
    private String genericName;
    private String brandName;
    private String manufacturerName;
    private String netContent;
    private String drugScheduleName;
    private boolean prescriptionRequired;
    private String hsnCode;
    private String batchNo;
    private String expiryDate; // e.g., "12/28", "2028-12-31"
    private int quantity = 0;
    private BigDecimal decimalQuantity;
    private String uom = "PCS";
    private int freeQuantity = 0;
    private BigDecimal ptr = BigDecimal.ZERO; // Price to Retailer (gross ex-GST rate before discount)
    private BigDecimal purchaseRate = BigDecimal.ZERO; // Taxable purchase rate after trade discount
    private BigDecimal mrp = BigDecimal.ZERO;
    private BigDecimal sellingRate = BigDecimal.ZERO;
    private BigDecimal wholesaleRate = BigDecimal.ZERO;
    private BigDecimal discountPercent = BigDecimal.ZERO;
    private BigDecimal taxPercent = BigDecimal.ZERO; // CGST + SGST or IGST
    private BigDecimal cgstPercent = BigDecimal.ZERO;
    private BigDecimal sgstPercent = BigDecimal.ZERO;
    private BigDecimal igstPercent = BigDecimal.ZERO;
    private BigDecimal cessPercent = BigDecimal.ZERO;
    private BigDecimal packSize;
    private transient BigDecimal effectivePackSize = BigDecimal.ONE;
    private transient boolean packSizeOverridden;
    
    // Status of matching
    private String status = "NEW"; // MATCHED, FUZZY, NEW, UNRESOLVED
    private int matchedItemId = 0; // ID of the matched Item in database
    private String matchedItemName; // Name of the matched Item in database

    // Apparel / Retail variant attributes
    private String styleCode;
    private String size;
    private String color;
    private int matchedVariantId = 0;
    private String matchedVariantName;

    private BigDecimal extractionConfidence = BigDecimal.ZERO;
    private String confidenceSource = "heuristic_completeness";
    private boolean userEdited;
    private Map<String, String> fieldProvenance = new HashMap<>();

    public void setQuantity(int quantity) {
        this.quantity = quantity;
        this.decimalQuantity = BigDecimal.valueOf(quantity);
    }

    public void setDecimalQuantity(BigDecimal decimalQuantity) {
        this.decimalQuantity = decimalQuantity;
        this.quantity = decimalQuantity != null ? decimalQuantity.intValue() : 0;
    }

    /** Returns exact decimal quantity when present, otherwise integer quantity. */
    public BigDecimal getEffectiveDecimalQuantity() {
        if (decimalQuantity != null && decimalQuantity.compareTo(BigDecimal.ZERO) > 0) {
            return decimalQuantity;
        }
        return BigDecimal.valueOf(quantity);
    }
}
