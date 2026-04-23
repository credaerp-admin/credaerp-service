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
    private int batchId;
    private String itemName;
    private String genericName;
    private String manufacturerName;
    private String vendorName;
    private String batchNo;
    private String hsnCode;
    private LocalDate expiryDate;
    private int quantity;
    private int looseQuantity;           // Individual pieces (e.g., 5 tablets)
    private BigDecimal unitRatio = BigDecimal.ONE; // Pieces per pack (e.g., 10)
    private boolean isLoose;              // Flag for loose sale mode
    private int freeQuantity;            // Bonus/Promotional quantity (reduces stock but doesn't affect bill)
    private BigDecimal mrp = BigDecimal.ZERO;              // MRP (includes tax)
    private BigDecimal itemPrice = BigDecimal.ZERO;        // Base price before tax
    private BigDecimal discountPercent = BigDecimal.ZERO;  // Discount percentage on MRP
    private BigDecimal discountAmount = BigDecimal.ZERO;   // Calculated discount amount
    private BigDecimal taxableValue = BigDecimal.ZERO;     // Item price after discount
    private BigDecimal taxPercent = BigDecimal.ZERO;       // Tax percentage (e.g., 12%)
    private String gstSupplyCategory = "TAXABLE";
    private BigDecimal cgstAmount = BigDecimal.ZERO;       // CGST amount
    private BigDecimal sgstAmount = BigDecimal.ZERO;       // SGST amount
    private BigDecimal taxAmount = BigDecimal.ZERO;        // Total tax (CGST + SGST)
    private BigDecimal netAmount = BigDecimal.ZERO;        // Final amount = Item Price + CGST + SGST
    private BigDecimal purchaseRate = BigDecimal.ZERO;      // Your cost price
    private int availableQuantity;       // Sellable quantity in the selected batch at add time
    private boolean isPrescriptionRequired;  // Regulatory flag
    private String drugScheduleName;        // H, H1, X, G etc.
    private String rackName;


    /**
     * Helper to get total pieces for stock deduction.
     */
    /**
     * Helper to get total pieces for stock deduction.
     * Uses double precision to handle non-integer unit ratios (e.g., 10.5 pieces/pack).
     */
    public BigDecimal getUnitRatio() {
        return unitRatio != null && unitRatio.compareTo(BigDecimal.ZERO) > 0 ? unitRatio : BigDecimal.ONE;
    }

    public int getTotalPieces() {
        BigDecimal ratio = getUnitRatio();
        return (int) ((quantity + freeQuantity) * ratio.doubleValue() + looseQuantity);
    }
}
