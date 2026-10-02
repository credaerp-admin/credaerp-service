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

    // Pharmacy Pack-Size & Unit-Pricing Semantics (Phase 2)
    private BigDecimal packSize;
    private BigDecimal purchasePackPrice;
    private BigDecimal salePackPrice;
    private BigDecimal unitPurchasePrice;
    private BigDecimal unitSalePrice;

    // Archival Audit Metadata
    private java.time.LocalDateTime archivedAt;
    private Integer archivedBy;
    private String archiveReason;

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
     * Loose sale is meaningful only for discrete solid dosage units. Liquids,
     * weights, bottles, vials and other whole-container products must remain
     * whole-pack sales even if stale data has the flag enabled.
     */
    public boolean isLooseSaleEligible() {
        return isLooseSaleEligible(unitCode, netContent);
    }

    public static boolean isLooseSaleEligible(String unitCode, String netContent) {
        String unit = unitCode == null ? "" : unitCode.trim().toUpperCase(java.util.Locale.ENGLISH);
        String content = netContent == null ? "" : netContent.trim().toUpperCase(java.util.Locale.ENGLISH);
        String evidence = unit + " " + content;

        boolean discreteUnit = unit.matches("TAB(?:LET)?S?|CAP(?:SULE)?S?|PILLS?|PCS?|NOS|STRIP|SACHET|SUPP(?:OSITORY)?");
        if (discreteUnit) {
            return true;
        }

        // A known non-discrete unit (for example ML, BOTTLE, VIAL or GM) is
        // never converted into piece sales. This also prevents a label such
        // as "1x10 CAP" from overriding a bottle/container unit.
        if (!unit.isBlank()) {
            return false;
        }

        // Volume, weight, concentration and whole-container dosage forms are
        // not individual-piece sales in a pharmacy counter.
        if (evidence.matches(".*\\b(ML|L|LITRE|LITER|MG|MCG|G|GM|KG|%|MG/ML|ML/DOSE)\\b.*")
                || evidence.matches(".*\\b(SYRUP|SOLUTION|SUSPENSION|DROPS?|BOTTLE|VIAL|AMP(?:OULE)?|INJ(?:ECTION)?|TUBE|CREAM|OINTMENT|GEL|LOTION|SPRAY|PUFF|RESPULE|NEBULE)\\b.*")) {
            return false;
        }

        // When the unit master is missing, require explicit discrete evidence
        // in the pack label rather than guessing from an arbitrary number.
        return content.matches(".*\\b(TAB(?:LET)?S?|CAP(?:SULE)?S?|PILLS?|PCS?|NOS|STRIP|SACHET|SUPP(?:OSITORY)?)\\b.*");
    }

    /**
     * User-centric Multiplier Logic:
     * Dolo (Ratio 1, Net Content 15 TABS) -> Multiplier 15
     * Syrup (Ratio 1, Net Content 100 ML) -> Multiplier 1
     */
    public BigDecimal getStockMultiplier() {
        return getEffectivePackSize();
    }

    public BigDecimal getEffectivePackSize() {
        if (packSize != null && packSize.compareTo(BigDecimal.ONE) > 0) {
            return packSize;
        }
        if (ratio != null && ratio.compareTo(BigDecimal.ONE) > 0) {
            return ratio;
        }
        String evidence = (netContent != null ? netContent : "") + " " + (unitCode != null ? unitCode : "");
        if (!evidence.isBlank()) {
            String upperContent = evidence.toUpperCase(java.util.Locale.ENGLISH).trim();
            java.util.regex.Matcher m1 = java.util.regex.Pattern.compile("(?:\\d+\\s*[xX*]\\s*)(\\d+(?:\\.\\d+)?)").matcher(upperContent);
            if (m1.find()) {
                try { return new BigDecimal(m1.group(1)); } catch (Exception e) {}
            }
            java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(TAB|CAP|PC|PILL|SUPP|VAG|STRIP|TABS|CAPS|TABLET|TABLETS|CAPSULE|CAPSULES|'S)").matcher(upperContent);
            if (m2.find()) {
                try { return new BigDecimal(m2.group(1)); } catch (Exception e) {}
            }
            try {
                BigDecimal parsed = new BigDecimal(upperContent);
                if (parsed.compareTo(BigDecimal.ZERO) > 0) {
                    return parsed;
                }
            } catch (Exception ignored) {}
        }
        return getUnitRatio();
    }

    public BigDecimal getDerivedUnitSalePrice() {
        if (unitSalePrice != null && unitSalePrice.compareTo(BigDecimal.ZERO) > 0) {
            return unitSalePrice;
        }
        BigDecimal ps = getEffectivePackSize();
        BigDecimal price = salePackPrice != null && salePackPrice.compareTo(BigDecimal.ZERO) > 0 ? salePackPrice : (sellingRate != null ? sellingRate : mrp);
        if (price != null && ps.compareTo(BigDecimal.ZERO) > 0) {
            return price.divide(ps, 4, java.math.RoundingMode.HALF_UP);
        }
        return price != null ? price : BigDecimal.ZERO;
    }

    public BigDecimal getDerivedUnitPurchasePrice() {
        if (unitPurchasePrice != null && unitPurchasePrice.compareTo(BigDecimal.ZERO) > 0) {
            return unitPurchasePrice;
        }
        BigDecimal ps = getEffectivePackSize();
        BigDecimal price = purchasePackPrice != null && purchasePackPrice.compareTo(BigDecimal.ZERO) > 0 ? purchasePackPrice : purchaseRate;
        if (price != null && ps.compareTo(BigDecimal.ZERO) > 0) {
            return price.divide(ps, 4, java.math.RoundingMode.HALF_UP);
        }
        return price != null ? price : BigDecimal.ZERO;
    }
}
