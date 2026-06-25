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
    private String gstSupplyCategory = "TAXABLE";
    /** Optional ad valorem cess % on taxable (0 = none). */
    private BigDecimal cessPercent = BigDecimal.ZERO;
    private String taxType;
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

    // Retail-specific fields (clothing, fashion, general retail)
    private String color;
    private String size;
    private String styleCode;
    private String material;
    private String gender;

    // Added field to capture the item's unit code
    private String unitCode;

    public String getPackingDisplay() {
        return formatPackingDisplay(netContent, unitCode);
    }

    public static String formatPackingDisplay(String netContent, String unitCode) {
        if (netContent == null || netContent.isBlank()) {
            return unitCode != null ? unitCode : "";
        }
        if (unitCode == null || unitCode.isBlank()) {
            return netContent;
        }
        String uc = unitCode.toUpperCase().trim();
        String nc = netContent.toUpperCase().trim();
        if (nc.contains(uc) || 
            (uc.equals("TAB") && nc.contains("TABLET")) || 
            (uc.equals("CAP") && nc.contains("CAPSULE")) ||
            (uc.equals("BOTTLE") && nc.contains("BTL"))) {
            return netContent;
        }
        return netContent + " " + unitCode;
    }

    public BigDecimal getUnitRatio() {
        return ratio != null && ratio.compareTo(BigDecimal.ZERO) > 0 ? ratio : BigDecimal.ONE;
    }

    /**
     * User-centric Multiplier Logic:
     * Dolo (Ratio 1, Net Content 15 TABS) -> Multiplier 15
     * Syrup (Ratio 1, Net Content 100 ML) -> Multiplier 1
     */
    public BigDecimal getStockMultiplier() {
        BigDecimal baseRatio = getUnitRatio();
        // If not a loose sale item, it is sold by whole pack/bottle. Multiplier must be 1.0.
        if (!isLooseSale) {
            return baseRatio;
        }
        if (netContent == null || netContent.isBlank()) {
            return baseRatio;
        }

        String upperContent = netContent.toUpperCase(java.util.Locale.ENGLISH);
        
        // Multiplier should be 1 for liquids/powders unless explicitly marked as multiple containers
        if (upperContent.contains("ML") || upperContent.contains(" L") || 
            upperContent.contains("GM") || upperContent.contains("KG")) {
            return baseRatio;
        }

        // Try to match formats like "1x15 TABS" or "10 * 15" where the second number is the content
        java.util.regex.Matcher m1 = java.util.regex.Pattern.compile("(?:\\d+\\s*[xX*]\\s*)(\\d+(?:\\.\\d+)?)").matcher(upperContent);
        if (m1.find()) {
            try { return baseRatio.multiply(new BigDecimal(m1.group(1))); } catch (Exception e) {}
        }

        // Try to match formats where the number is right before TAB/CAP/PC/PILL (e.g., "15 TABS")
        java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(TAB|CAP|PC|PILL|SUPP|VAG)").matcher(upperContent);
        if (m2.find()) {
            try { return baseRatio.multiply(new BigDecimal(m2.group(1))); } catch (Exception e) {}
        }

        // Fallback to the first number, but try to be smart if the first number is 1 (e.g., "1 Strip of 15")
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(upperContent);
        if (matcher.find()) {
            try {
                BigDecimal firstMatch = new BigDecimal(matcher.group(1));
                if (firstMatch.compareTo(BigDecimal.ONE) == 0 && matcher.find()) {
                    // If the first number is 1 and there is a second number, it's likely the pack size
                    return baseRatio.multiply(new BigDecimal(matcher.group(1)));
                }
                return baseRatio.multiply(firstMatch);
            } catch (Exception e) {
                return baseRatio;
            }
        }

        return baseRatio;
    }
}
