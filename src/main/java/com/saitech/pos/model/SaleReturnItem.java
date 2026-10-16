package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SaleReturnItem {
    private int id;
    private int returnId;
    private int salesItemId;
    private int itemId;
    private int batchId;
    private Integer variantId;
    private String variantName;
    private String itemName;
    private String manufacturerName;
    private String netContent;
    private String batchNo;
    private LocalDate expiryDate;
    private int quantity;
    private int looseQuantity;
    private int freeQuantity;
    private BigDecimal unitRatio = BigDecimal.ONE;
    private BigDecimal mrp = BigDecimal.ZERO;
    private BigDecimal price = BigDecimal.ZERO;            // Base price before tax
    private BigDecimal discountAmount = BigDecimal.ZERO;
    private BigDecimal taxableValue = BigDecimal.ZERO;
    private BigDecimal taxPercent = BigDecimal.ZERO;
    private String gstSupplyCategory = "TAXABLE";
    private BigDecimal taxAmount = BigDecimal.ZERO;
    private BigDecimal cgstAmount = BigDecimal.ZERO;
    private BigDecimal sgstAmount = BigDecimal.ZERO;
    private BigDecimal igstAmount = BigDecimal.ZERO;
    private BigDecimal netAmount = BigDecimal.ZERO;
    private BigDecimal cessAmount = BigDecimal.ZERO;

    public BigDecimal getUnitRatio() {
        return unitRatio != null && unitRatio.compareTo(BigDecimal.ZERO) > 0 ? unitRatio : BigDecimal.ONE;
    }

    public int getTotalPieces() {
        return com.saitech.pos.util.PharmacyQuantityUtil.computeStockUnits(
                quantity, freeQuantity, looseQuantity, getUnitRatio(), netContent, null);
    }
}
