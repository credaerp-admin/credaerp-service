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

    public static BigDecimal effectiveStockMultiplier(BigDecimal packSize, BigDecimal unitRatio,
                                                       String netContent, String unitCode) {
        if (isWholeContainerStock(unitCode, netContent)) {
            return BigDecimal.ONE;
        }

        BigDecimal configured = firstPositive(packSize, unitRatio);
        if (configured.compareTo(BigDecimal.ONE) > 0) {
            return configured;
        }

        BigDecimal parsedDiscreteCount = parseDiscreteCount(netContent, unitCode);
        if (parsedDiscreteCount.compareTo(BigDecimal.ONE) > 0) {
            return parsedDiscreteCount;
        }

        return configured;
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

        if (unit.matches("TAB(?:LET)?S?|CAP(?:SULE)?S?|PILLS?|PCS?|NOS|STRIP|SUPP(?:OSITORY)?")) {
            return false;
        }
        if (unit.matches("ML|L|LITRE|LITER|MG|MCG|G|GM|KG|BOTTLE|BTL|VIAL|AMP|AMPOULE|TUBE|JAR|SPRAY")) {
            return true;
        }
        if (evidence.matches(".*\\b(TAB|CAP|PC|PILL|SUPP|VAG|STRIP|TABS|CAPS|TABLET|TABLETS|CAPSULE|CAPSULES)\\b.*")
                || evidence.matches(".*\\d+(?:\\.\\d+)?\\s*'S\\b.*")) {
            return false;
        }
        return evidence.matches(".*\\b(ML|L|LITRE|LITER|MG|MCG|G|GM|KG|MG/ML|ML/DOSE|%)\\b.*")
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
