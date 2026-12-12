package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ItemBatch {
    private int id;
    private int itemId;
    private String itemName;
    private int vendorId;
    private String vendorName;
    private String batchNo;
    private LocalDate expiryDate;
    private int quantity;
    private BigDecimal purchaseRate;
    private BigDecimal mrp;
    private String netContent;
    private String unitCode;
    private String createdAt;
    private BigDecimal packSize;

    public String getFormattedExpiryDate() {
        return expiryDate != null ? expiryDate.format(java.time.format.DateTimeFormatter.ofPattern("MM/yy")) : "";
    }

    public BigDecimal getEffectivePackSize() {
        return com.saitech.pos.util.PharmacyQuantityUtil.effectiveStockMultiplier(
                packSize, null, netContent, unitCode);
    }
}
