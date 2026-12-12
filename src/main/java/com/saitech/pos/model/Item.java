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
    private BigDecimal wholesaleRate;
    private String season;
    private String gsm;
    private String composition;
    private String imagePath;

    // Added field to capture the item's unit code
    private String unitCode;
    private String variantSummary;
    private String mrpRangeDisplay;
    private String salePriceRangeDisplay;

    public String getPackingDisplay() {
        String pd = formatPackingDisplay(netContent, unitCode);
        BigDecimal eff = getEffectivePackSize();
        boolean isBareUnit = pd == null || pd.isBlank() 
                || pd.equalsIgnoreCase("TAB") || pd.equalsIgnoreCase("TABS") || pd.equalsIgnoreCase("TABLET") || pd.equalsIgnoreCase("TABLETS")
                || pd.equalsIgnoreCase("CAP") || pd.equalsIgnoreCase("CAPS") || pd.equalsIgnoreCase("CAPSULE") || pd.equalsIgnoreCase("CAPSULES")
                || pd.equalsIgnoreCase("STRIP") || pd.equalsIgnoreCase("STRIPS")
                || pd.equalsIgnoreCase("NOS") || pd.equalsIgnoreCase("PIECE") || pd.equalsIgnoreCase("PCS")
                || pd.equalsIgnoreCase("1 Unit");
        if (isBareUnit && eff.compareTo(BigDecimal.ONE) > 0) {
            return "Pack of " + eff.intValue();
        }
        return pd;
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
            (uc.equals("BOTTLE") && nc.contains("BTL")) ||
            (uc.equals("PCS") && (nc.contains("PC") || nc.contains("PIECE"))) ||
            (uc.equals("PC") && nc.contains("PCS"))) {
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

        if (com.saitech.pos.util.PharmacyQuantityUtil.isDecimalUom(unit)) {
            return true;
        }
        if (com.saitech.pos.util.PharmacyQuantityUtil.isWholeContainerStock(unitCode, netContent)) {
            return false;
        }
        boolean discreteUnit = unit.matches("TAB(?:LET)?S?|CAP(?:SULE)?S?|PILLS?|PCS?|NOS|STRIP|SACHET|SUPP(?:OSITORY)?");
        if (discreteUnit) {
            return true;
        }

        if (unit.matches("CM|YD|YARD|ROLL|THAAN|PAIR|SET|SUIT")) {
            return false;
        }

        if (unit.matches("BOX|PACK|DOZ(?:EN)?")) {
            return !evidence.matches(".*\\b(ML|L|LITRE|LITER|MG|MCG|G|GM|KG|MTR|METER|METRE|CM|YD|YARD|PAIR|SET|SUIT)\\b.*");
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
        return com.saitech.pos.util.PharmacyQuantityUtil.effectiveStockMultiplier(
                packSize, ratio, netContent, unitCode, name);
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
