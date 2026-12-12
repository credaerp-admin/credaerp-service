package com.saitech.pos.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PharmacyQuantityUtil {
    private static final Pattern PACK_MULTIPLIER_PATTERN =
            Pattern.compile("(?:\\d+\\s*[xX*]\\s*)(\\d+(?:\\.\\d+)?)");
    private static final Pattern DISCRETE_COUNT_PATTERN =
            Pattern.compile("(?:STRIP\\s+OF\\s+)?(\\d+(?:\\.\\d+)?)\\s*(TAB|CAP|PC|PILL|SUPP|VAG|STRIP|TABS|CAPS|TABLET|TABLETS|CAPSULE|CAPSULES|'S)");
    private static final Pattern LEADING_DISCRETE_COUNT_PATTERN =
            Pattern.compile("^(\\d+(?:\\.\\d+)?)");

    private PharmacyQuantityUtil() {
    }

    public static BigDecimal computeNetQuantityUnits(int packs, int looseUnits, BigDecimal packSize) {
        BigDecimal effectivePackSize = normalizePackSize(packSize);
        BigDecimal packedUnits = BigDecimal.valueOf(packs).multiply(effectivePackSize);
        return packedUnits.add(BigDecimal.valueOf(looseUnits)).setScale(4, RoundingMode.HALF_UP);
    }

    public static BigDecimal computeEffectivePackCount(int packs, int looseUnits, BigDecimal packSize) {
        BigDecimal effectivePackSize = normalizePackSize(packSize);
        BigDecimal loosePackCount = BigDecimal.valueOf(looseUnits).divide(effectivePackSize, 8, RoundingMode.HALF_UP);
        return BigDecimal.valueOf(packs).add(loosePackCount).setScale(4, RoundingMode.HALF_UP);
    }

    public static BigDecimal calculateTotalValue(BigDecimal packPrice, int packs, int looseUnits, BigDecimal packSize) {
        if (packPrice == null || packPrice.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal effectivePackCount = computeEffectivePackCount(packs, looseUnits, packSize);
        return packPrice.multiply(effectivePackCount).setScale(2, RoundingMode.HALF_UP);
    }

    private static final Pattern EXPLICIT_NAME_PACK_PATTERN =
            Pattern.compile("(?:STRIP\\s+OF\\s+|BOX\\s+OF\\s+|PACK\\s+OF\\s+|1\\s*[xX*]\\s*)(\\d+)|\\b(\\d+)\\s*'\\s*S\\b|\\b(\\d+)\\s*S\\b|(?:\\[|\\(|\\b)(\\d+)\\s*(?:TAB|TABLET|CAP|CAPSULE|PILL|PC|NOS|STRIP)S?(?:\\]|\\)|\\b)");

    private static final java.util.Set<Integer> COMMON_DOSAGE_STRENGTHS = java.util.Set.of(
            1, 2, 4, 5, 8, 10, 16, 20, 25, 40, 50, 75, 100, 125, 150, 200, 250, 300, 400, 500, 625, 650, 800, 1000
    );

    public static BigDecimal effectiveStockMultiplier(BigDecimal packSize, BigDecimal unitRatio,
                                                       String netContent, String unitCode) {
        return effectiveStockMultiplier(packSize, unitRatio, netContent, unitCode, null);
    }

    private static final BigDecimal SUB_UNIT_THOUSAND = new BigDecimal("1000");
    private static final BigDecimal SUB_UNIT_HUNDRED = new BigDecimal("100");

    /**
     * Maps continuous/decimal measurement UOMs (KGS/KG/LTR -> 1000 grams/ml, MTR -> 100 cm)
     * onto integer base sub-units while leaving piece/count units at 1.
     */
    public static BigDecimal subUnitMultiplierForUom(String uom) {
        String norm = normalize(uom);
        if (norm.isEmpty()) {
            return BigDecimal.ONE;
        }
        if (norm.equals("KGS") || norm.equals("KG") || norm.equals("KILOGRAM") || norm.equals("KILOGRAMS")
                || norm.equals("LTR") || norm.equals("LTRS") || norm.equals("LITRE") || norm.equals("LITRES")
                || norm.equals("LITER") || norm.equals("LITERS")) {
            return SUB_UNIT_THOUSAND;
        }
        if (norm.equals("MTR") || norm.equals("MTRS") || norm.equals("METER") || norm.equals("METERS")
                || norm.equals("METRE") || norm.equals("METRES")) {
            return SUB_UNIT_HUNDRED;
        }
        return BigDecimal.ONE;
    }

    public static boolean isDecimalUom(String uom) {
        return subUnitMultiplierForUom(uom).compareTo(BigDecimal.ONE) > 0;
    }

    public static boolean isDecimalMeasurementRatio(BigDecimal unitRatio) {
        return unitRatio != null && unitRatio.compareTo(SUB_UNIT_HUNDRED) >= 0;
    }

    public static String formatBaseUnitsAsPacks(int baseUnits, BigDecimal unitRatio) {
        if (baseUnits <= 0) {
            return "0";
        }
        BigDecimal ratio = normalizePackSize(unitRatio);
        BigDecimal packs = BigDecimal.valueOf(baseUnits)
                .divide(ratio, 3, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        return packs.scale() < 0 ? packs.setScale(0).toPlainString() : packs.toPlainString();
    }

    public static BigDecimal toPacksDecimal(int wholeQty, int looseQty, BigDecimal unitRatio) {
        BigDecimal ratio = normalizePackSize(unitRatio);
        int ratioInt = Math.max(1, ratio.intValue());
        int baseUnits = Math.max(wholeQty, 0) * ratioInt + Math.max(looseQty, 0);
        if (baseUnits <= 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(baseUnits).divide(ratio, 6, RoundingMode.HALF_UP);
    }

    public static String formatStockWithUnit(int baseUnits, BigDecimal unitRatio, String unitCode) {
        if (isDecimalMeasurementRatio(unitRatio)) {
            String qtyStr = formatBaseUnitsAsPacks(baseUnits, unitRatio);
            return (unitCode != null && !unitCode.isBlank())
                    ? qtyStr + " " + unitCode.trim().toUpperCase(Locale.ENGLISH)
                    : qtyStr;
        }
        return String.valueOf(baseUnits);
    }

    public static String formatSignedStockDifference(int signedBaseUnits, BigDecimal unitRatio, String unitCode) {
        if (signedBaseUnits == 0) {
            return "0";
        }
        if (isDecimalMeasurementRatio(unitRatio)) {
            String sign = signedBaseUnits > 0 ? "+" : "-";
            String formatted = sign + formatBaseUnitsAsPacks(Math.abs(signedBaseUnits), unitRatio);
            return (unitCode != null && !unitCode.isBlank())
                    ? formatted + " " + unitCode.trim().toUpperCase(Locale.ENGLISH)
                    : formatted;
        }
        return String.valueOf(signedBaseUnits);
    }

    public static int parsePacksInputToBaseUnits(String rawInput, BigDecimal unitRatio) {
        String trimmed = rawInput != null ? rawInput.trim().replaceAll("\\s*[a-zA-Z]+$", "").trim() : "";
        if (trimmed.isEmpty()) {
            return 0;
        }
        try {
            BigDecimal parsed = new BigDecimal(trimmed);
            if (parsed.compareTo(BigDecimal.ZERO) <= 0) {
                return 0;
            }
            return parsed.multiply(normalizePackSize(unitRatio))
                    .setScale(0, RoundingMode.HALF_UP)
                    .intValue();
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    public static BigDecimal effectiveStockMultiplier(BigDecimal packSize, BigDecimal unitRatio,
                                                       String netContent, String unitCode, String name) {
        if (isWholeContainerStock(unitCode, netContent)) {
            return BigDecimal.ONE;
        }

        BigDecimal configured = firstPositive(packSize, unitRatio);
        BigDecimal uomMult = subUnitMultiplierForUom(unitCode);
        if (uomMult.compareTo(BigDecimal.ONE) > 0) {
            return configured.compareTo(BigDecimal.ONE) > 0 ? configured : uomMult;
        }
        if (configured.compareTo(BigDecimal.ONE) > 0) {
            return configured;
        }

        BigDecimal parsedDiscreteCount = parseDiscreteCount(netContent, unitCode);
        if (parsedDiscreteCount.compareTo(BigDecimal.ONE) > 0) {
            return parsedDiscreteCount;
        }

        if (name != null && !name.isBlank()) {
            BigDecimal parsedFromName = parseDiscreteCountFromName(name);
            if (parsedFromName.compareTo(BigDecimal.ONE) > 0) {
                return parsedFromName;
            }
        }

        return configured;
    }

    public static BigDecimal parseDiscreteCountFromName(String name) {
        if (name == null || name.isBlank()) return BigDecimal.ONE;
        String upper = name.toUpperCase(Locale.ENGLISH).trim();
        Matcher m = EXPLICIT_NAME_PACK_PATTERN.matcher(upper);
        while (m.find()) {
            String digits = m.group(1) != null ? m.group(1) : (m.group(2) != null ? m.group(2) : (m.group(3) != null ? m.group(3) : m.group(4)));
            if (digits != null) {
                try {
                    int val = Integer.parseInt(digits);
                    if (val > 1) {
                        boolean isExplicit = m.group(1) != null || m.group(2) != null || m.group(3) != null;
                        if (isExplicit && val <= 500) {
                            return BigDecimal.valueOf(val);
                        }
                        if (!COMMON_DOSAGE_STRENGTHS.contains(val) && val <= 120) {
                            return BigDecimal.valueOf(val);
                        }
                    }
                } catch (Exception ignored) {}
            }
        }
        return BigDecimal.ONE;
    }

    public static BigDecimal computeNetQuantityUnits(int packs, int looseUnits, BigDecimal packSize,
                                                     String netContent, String unitCode) {
        BigDecimal effectivePackSize = effectiveStockMultiplier(packSize, BigDecimal.ONE, netContent, unitCode);
        BigDecimal packedUnits = BigDecimal.valueOf(packs).multiply(effectivePackSize);
        return packedUnits.add(BigDecimal.valueOf(looseUnits)).setScale(4, RoundingMode.HALF_UP);
    }

    public static int computeStockUnits(int packs, int freePacks, int looseUnits, BigDecimal packSize,
                                        String netContent, String unitCode) {
        BigDecimal effectivePackSize = effectiveStockMultiplier(packSize, BigDecimal.ONE, netContent, unitCode);
        return BigDecimal.valueOf((long) packs + freePacks)
                .multiply(effectivePackSize)
                .add(BigDecimal.valueOf(looseUnits))
                .setScale(0, RoundingMode.HALF_UP)
                .intValue();
    }

    public static boolean isWholeContainerStock(String unitCode, String netContent) {
        String unit = normalize(unitCode);
        String content = normalize(netContent);
        String evidence = (unit + " " + content).trim();

        if (isDecimalUom(unit)) {
            return false;
        }
        if (unit.matches("TAB(?:LET)?S?|CAP(?:SULE)?S?|PILLS?|STRIP|SUPP(?:OSITORY)?")) {
            return false;
        }
        if (unit.matches("ML|L|MG|MCG|G|GM|BOTTLE|BTL|VIAL|AMP|AMPOULE|TUBE|JAR|SPRAY")) {
            return true;
        }
        if (evidence.matches(".*\\b(TAB|CAP|PC|PILL|SUPP|VAG|STRIP|TABS|CAPS|TABLET|TABLETS|CAPSULE|CAPSULES)\\b.*")
                || evidence.matches(".*\\d+(?:\\.\\d+)?\\s*'S\\b.*")) {
            return false;
        }
        return evidence.matches(".*\\b(ML|MG|MCG|G|GM|MG/ML|ML/DOSE|%)\\b.*")
                || evidence.matches(".*\\b(SYRUP|SOLUTION|SUSPENSION|DROPS?|BOTTLE|BTL|VIAL|AMP(?:OULE)?|INJ(?:ECTION)?|TUBE|CREAM|OINTMENT|GEL|LOTION|SPRAY|PUFF|RESPULE|NEBULE)\\b.*");
    }

    private static BigDecimal parseDiscreteCount(String netContent, String unitCode) {
        String evidence = normalize((netContent == null ? "" : netContent) + " " + (unitCode == null ? "" : unitCode));
        if (evidence.isBlank()) {
            return BigDecimal.ONE;
        }

        Matcher multiplier = PACK_MULTIPLIER_PATTERN.matcher(evidence);
        if (multiplier.find()) {
            return parsePositive(multiplier.group(1));
        }

        Matcher count = DISCRETE_COUNT_PATTERN.matcher(evidence);
        if (count.find()) {
            return parsePositive(count.group(1));
        }

        if (evidence.matches(".*\\b(TAB|CAP|PC|PILL|SUPP|VAG|STRIP|TABS|CAPS|TABLET|TABLETS|CAPSULE|CAPSULES)\\b.*")) {
            Matcher leading = LEADING_DISCRETE_COUNT_PATTERN.matcher(evidence);
            if (leading.find()) {
                return parsePositive(leading.group(1));
            }
        }

        return BigDecimal.ONE;
    }

    private static BigDecimal firstPositive(BigDecimal preferred, BigDecimal fallback) {
        if (preferred != null && preferred.compareTo(BigDecimal.ZERO) > 0) {
            return preferred;
        }
        if (fallback != null && fallback.compareTo(BigDecimal.ZERO) > 0) {
            return fallback;
        }
        return BigDecimal.ONE;
    }

    private static BigDecimal parsePositive(String value) {
        try {
            BigDecimal parsed = new BigDecimal(value);
            return parsed.compareTo(BigDecimal.ZERO) > 0 ? parsed : BigDecimal.ONE;
        } catch (RuntimeException e) {
            return BigDecimal.ONE;
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ENGLISH);
    }

    private static BigDecimal normalizePackSize(BigDecimal packSize) {
        if (packSize == null || packSize.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ONE;
        }
        return packSize;
    }
}
