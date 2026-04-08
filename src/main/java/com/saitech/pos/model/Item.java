package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class Item {
    private int id;
    private String name;
    private String barcode;
    private String genericName;
    private String hsnCode;
    private int brandId;
    private String brandName;
    private int categoryId;
    private String categoryName;
    private int manufacturerId;
    private String manufacturerName;
    private int unitId;
    private int taxId;
    private String taxName;
    private BigDecimal taxPercentage;
    private int reorderLevel;
    private int currentStock;
    private BigDecimal mrp;
    private BigDecimal purchaseRate;
    private BigDecimal sellingRate;
    private BigDecimal ratio;
    private boolean isLooseSale;
    private String netContent;
    private BigDecimal markupPercentage;
    private String note;
    private boolean prescriptionRequired;
    private int drugScheduleId;
    private String drugScheduleName;
    private Integer rackId;
    private String rackName;
    private boolean active;
    private String createdAt;


    public BigDecimal getUnitRatio() {
        return ratio != null && ratio.compareTo(BigDecimal.ZERO) > 0 ? ratio : BigDecimal.ONE;
    }
}
