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
    /** Transient catalog barcode used to synchronize the live POS cart with mobile. */
    private transient String barcode;
    /** Transient catalog SKU used by the compact retail invoice layout. */
    private transient String sku;
    private int batchId;
    private Integer variantId;
    private String variantName;
    private String itemName;
    private String genericName;
    private String manufacturerName;
    private String vendorName;
    private String netContent;
    private String batchNo;
    private String hsnCode;
    private LocalDate expiryDate;
    private int quantity;
    private int looseQuantity;           // Individual pieces (e.g., 5 tablets)
    private BigDecimal unitRatio = BigDecimal.ONE; // Pieces per pack (e.g., 10)
    private boolean isLoose;              // Flag for loose sale mode
    private int freeQuantity;            // Bonus/Promotional quantity (reduces stock but doesn't affect bill)
    /** Printed tag MRP for Retail POS display (billing & discount rate lives in mrp). */
    private transient BigDecimal tagMrp;
    private BigDecimal mrp = BigDecimal.ZERO;              // Billing unit rate (MRP in Pharmacy; Sale/Wholesale Rate in Retail)
    private BigDecimal itemPrice = BigDecimal.ZERO;        // Base price before tax
    private BigDecimal discountPercent = BigDecimal.ZERO;  // Cash Discount percentage
    private BigDecimal flatDiscount = BigDecimal.ZERO;     // Flat cash discount (Rs.)
    private BigDecimal schemeDiscountPercent = BigDecimal.ZERO; // Scheme Discount percentage
    private BigDecimal discountAmount = BigDecimal.ZERO;   // Calculated total discount amount
    private BigDecimal taxableValue = BigDecimal.ZERO;     // Item price after discount
    private BigDecimal taxPercent = BigDecimal.ZERO;       // Tax percentage (e.g., 12%)
    private String gstSupplyCategory = "TAXABLE";
    private BigDecimal cgstAmount = BigDecimal.ZERO;       // CGST amount (intra-state)
    private BigDecimal sgstAmount = BigDecimal.ZERO;       // SGST amount (intra-state)
    private BigDecimal igstAmount = BigDecimal.ZERO;       // IGST amount (inter-state)
    private boolean interstate = false;                     // True if POS state != company state
    private BigDecimal taxAmount = BigDecimal.ZERO;        // Total tax (CGST + SGST + IGST)
    /** Cess % from item master (ad valorem on taxable); 0 when none. */
    private BigDecimal cessPercent = BigDecimal.ZERO;
    private BigDecimal cessAmount = BigDecimal.ZERO;
    private BigDecimal netAmount = BigDecimal.ZERO;        // Final amount = Item Price + Tax + Cess
    private BigDecimal purchaseRate = BigDecimal.ZERO;      // Your cost price

    // Phase 2 Pharmacy Pack-Size & Unit-Pricing fields
    private BigDecimal packSize;
    private BigDecimal salePackPrice;
    private BigDecimal unitSalePrice;
    private BigDecimal netQuantityUnits;

    // Transient fields for invoice-level discount distribution
    private BigDecimal allocatedDiscount = BigDecimal.ZERO;
    private BigDecimal adjustedTaxableValue = BigDecimal.ZERO;

    // Promotional scheme attribution (persisted on sales_item for audit/ROI reporting)
    private Integer promotionOfferId;
    private String promotionName;
    private BigDecimal promotionDiscountAmount = BigDecimal.ZERO;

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

    /** Item-master guard for selling individual pieces. */
    public boolean allowsLooseSale() {
        return isLoose;
    }

    public int getTotalPieces() {
        return com.saitech.pos.util.PharmacyQuantityUtil.computeStockUnits(
                quantity, freeQuantity, looseQuantity, getUnitRatio(), netContent, null);
    }
}
