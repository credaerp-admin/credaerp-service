package com.saitech.pos.model;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ItemVariant {
    private Integer id;
    private Integer itemId;
    private String sku;
    private String color;
    private String size;
    private String variantName; // e.g. "XL / Red"
    private String barcode;
    private BigDecimal mrp;
    private BigDecimal sellingRate;
    private BigDecimal purchaseRate;
    private BigDecimal wholesaleRate;
    private Integer currentStock;
    @lombok.Builder.Default
    private Integer reorderLevel = 0;
    @lombok.Builder.Default
    private boolean active = true;
    private Integer tenantId;
    private LocalDateTime createdAt;

    public BigDecimal getSellingPrice() { return sellingRate; }
    public void setSellingPrice(BigDecimal sellingPrice) { this.sellingRate = sellingPrice; }

    public static class ItemVariantBuilder {
        public ItemVariantBuilder sellingPrice(BigDecimal sellingPrice) {
            this.sellingRate = sellingPrice;
            return this;
        }
    }

    // Helper to build label if missing
    public String getDisplayLabel() {
        if (variantName != null && !variantName.isEmpty()) return variantName;
        StringBuilder sb = new StringBuilder();
        if (size != null && !size.isEmpty()) sb.append(size);
        if (color != null && !color.isEmpty()) {
            if (sb.length() > 0) sb.append(" / ");
            sb.append(color);
        }
        return sb.toString();
    }
}
