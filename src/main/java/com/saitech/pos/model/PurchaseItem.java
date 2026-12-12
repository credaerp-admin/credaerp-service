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
    private int batchId;
    private Integer variantId;
    private String itemName;
    private String genericName;
    private String hsnCode;
    private String batchNo;
    private LocalDate expiryDate;
    private int quantity;
    private int looseQuantity;
    private int freeQuantity;
    private BigDecimal unitRatio = BigDecimal.ONE;
    private BigDecimal ptr = BigDecimal.ZERO; // Price to Retailer (gross ex-GST rate before trade discount)
    private BigDecimal purchaseRate = BigDecimal.ZERO; // Net discounted ex-GST rate (taxable base)
    private BigDecimal mrp = BigDecimal.ZERO;
    private BigDecimal sellingRate;
    private BigDecimal wholesaleRate;
    private BigDecimal discountPercent = BigDecimal.ZERO; // Cash Discount %
    private BigDecimal schemeDiscountPercent = BigDecimal.ZERO; // Scheme Discount %
    private BigDecimal discountAmount = BigDecimal.ZERO;
    private BigDecimal taxPercent = BigDecimal.ZERO;
    private BigDecimal cgstAmount = BigDecimal.ZERO;
    private BigDecimal sgstAmount = BigDecimal.ZERO;
    private BigDecimal igstAmount = BigDecimal.ZERO;
    private boolean interstate = false;
    private BigDecimal taxAmount = BigDecimal.ZERO;
    private BigDecimal cessAmount = BigDecimal.ZERO;
    private BigDecimal cessPercent = BigDecimal.ZERO;
    private BigDecimal netAmount = BigDecimal.ZERO;
    private BigDecimal landedCost = BigDecimal.ZERO;

    // Phase 2 Pharmacy Pack-Size & Unit-Pricing fields
    private BigDecimal packSize;
    private BigDecimal purchasePackPrice;
    private BigDecimal unitPurchasePrice;
    private BigDecimal netQuantityUnits;

    // Transient fields for invoice-level discount distribution
    private BigDecimal allocatedDiscount = BigDecimal.ZERO;
    private BigDecimal adjustedTaxableValue = BigDecimal.ZERO;

    private int adjustedQuantity;
    private int availableQuantity;
    private int availableBaseUnits;
    private int eligibleFreeQty;
    private int physicalStock;
    private int vendorId;
    private String vendorName;
    private String itcEligibility = "ELIGIBLE"; // ELIGIBLE, BLOCKED, REVERSED
    private String blockedReason;
    private String netContent;

    public BigDecimal getUnitRatio() {
        return unitRatio != null && unitRatio.compareTo(BigDecimal.ZERO) > 0 ? unitRatio : BigDecimal.ONE;
    }

    public int getTotalPieces() {
        return com.saitech.pos.util.PharmacyQuantityUtil.computeStockUnits(
                quantity, freeQuantity, looseQuantity, getUnitRatio(), netContent, null);
    }
}
