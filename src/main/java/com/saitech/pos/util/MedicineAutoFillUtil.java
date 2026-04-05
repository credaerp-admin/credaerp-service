package com.saitech.pos.util;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MedicineAutoFillUtil {
    private static final Pattern MULTIPACK_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*[xX*]\\s*(\\d+(?:\\.\\d+)?)");
    private static final Pattern SIMPLE_QUANTITY_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(ML|L|GM|G|KG|PCS|PC|TAB|TABS|TABLET|TABLETS|CAP|CAPS|CAPSULE|CAPSULES)");
    private static final Pattern CONTAINER_PATTERN = Pattern.compile(
            "\\b(STRIP|BOX|BOTTLE|VIAL|AMPOULE|AMP|SACHET|PACKET|PACK|KIT)\\b(?:\\s+OF)?\\s*(\\d+(?:\\.\\d+)?)\\s*(ML|L|GM|G|KG|TABLETS?|TABS?|CAPSULES?|CAPS?|PCS?|PIECES?)?",
            Pattern.CASE_INSENSITIVE);

    private MedicineAutoFillUtil() {
    }

    public record UnitSuggestion(String unitCode, String unitName, String unitSymbol,
                                 boolean looseUnit, boolean packingUnit) {
    }

    public static UnitSuggestion suggestUnit(String explicitUnitName, String explicitUnitSymbol,
                                             String packSizeLabel, String itemName,
                                             String genericName, String netContent) {
        if (hasText(explicitUnitName) || hasText(explicitUnitSymbol)) {
            return normalizeExplicitUnit(explicitUnitName, explicitUnitSymbol);
        }

        String packEvidence = upper(join(packSizeLabel, netContent));
        String descriptionEvidence = upper(join(itemName, genericName));

        Matcher containerMatcher = CONTAINER_PATTERN.matcher(packEvidence);
        if (containerMatcher.find()) {
            return switch (normalizeContainer(containerMatcher.group(1))) {
                case "STRIP" -> new UnitSuggestion("STRIP", "STRIP", "STRIP", false, true);
                case "BOX" -> new UnitSuggestion("BOX", "BOX", "BOX", false, true);
                case "BOTTLE" -> new UnitSuggestion("BOTTLE", "BOTTLE", "BTL", false, true);
                case "VIAL", "AMPOULE", "AMP" -> new UnitSuggestion("VIAL", "VIAL", "VIAL", false, true);
                case "SACHET", "PACKET", "PACK", "KIT" -> new UnitSuggestion("PCS", "PCS", "PCS", true, false);
                default -> null;
            };
        }

        if (containsAny(packEvidence, "ML", "LITRE", "LITER") || containsAny(descriptionEvidence,
                "SYRUP", "SUSPENSION", "DROPS", "DROP", "LOTION", "SOLUTION", "MOUTHWASH", "LIQUID", "TONIC")) {
            return new UnitSuggestion("ML", "ML", "ML", true, false);
        }

        if (containsAny(packEvidence, "GM", " KG")
                || containsAny(descriptionEvidence, "OINTMENT", "CREAM", "GEL", "PASTE", "POWDER")) {
            return new UnitSuggestion("GM", "GM", "GM", true, false);
        }

        if (containsAny(descriptionEvidence, "TABLET", " TAB", "CAPSULE", " CAP", "SOFTGEL", "SOFGEL", "INJECTION",
                "VIAL", "AMPOULE", "AMP", "RESPULE", "SACHET", "KIT")) {
            return new UnitSuggestion("PCS", "PCS", "PCS", true, false);
        }

        return null;
    }

    public static BigDecimal suggestRatio(String packSizeLabel, UnitSuggestion unitSuggestion) {
        if (!hasText(packSizeLabel)) {
            return null;
        }
        String normalized = upper(packSizeLabel);

        Matcher containerMatcher = CONTAINER_PATTERN.matcher(normalized);
        if (containerMatcher.find()) {
            String qty = containerMatcher.group(2);
            if (hasText(qty)) {
                try {
                    return new BigDecimal(qty);
                } catch (Exception e) {
                    return BigDecimal.ONE;
                }
            }
            return BigDecimal.ONE;
        }

        Matcher multipackMatcher = MULTIPACK_PATTERN.matcher(normalized);
        if (multipackMatcher.find()) {
            BigDecimal left = new BigDecimal(multipackMatcher.group(1));
            BigDecimal right = new BigDecimal(multipackMatcher.group(2));
            return left.multiply(right);
        }

        Matcher simpleQuantityMatcher = SIMPLE_QUANTITY_PATTERN.matcher(normalized);
        if (simpleQuantityMatcher.find()) {
            String quantity = simpleQuantityMatcher.group(1);
            String unit = simpleQuantityMatcher.group(2);
            if (unitSuggestion == null || matchesUnit(unitSuggestion, unit)) {
                return new BigDecimal(quantity);
            }
        }

        return null;
    }

    public static String chooseNetContent(String explicitNetContent, String packSizeLabel) {
        if (hasText(explicitNetContent)) {
            return explicitNetContent.trim().toUpperCase(Locale.ENGLISH);
        }
        String fromPackLabel = extractNetContentFromPackLabel(packSizeLabel);
        if (hasText(fromPackLabel)) {
            return fromPackLabel;
        }
        if (hasText(packSizeLabel)) {
            return packSizeLabel.trim().toUpperCase(Locale.ENGLISH);
        }
        return null;
    }

    public static String extractNetContentFromPackLabel(String packSizeLabel) {
        if (!hasText(packSizeLabel)) {
            return null;
        }
        String normalized = upper(packSizeLabel);
        Matcher containerMatcher = CONTAINER_PATTERN.matcher(normalized);
        if (containerMatcher.find()) {
            return normalizeNetContent(containerMatcher.group(2), containerMatcher.group(3));
        }

        Matcher simpleQuantityMatcher = SIMPLE_QUANTITY_PATTERN.matcher(normalized);
        if (simpleQuantityMatcher.find()) {
            return normalizeNetContent(simpleQuantityMatcher.group(1), simpleQuantityMatcher.group(2));
        }
        return null;
    }

    private static UnitSuggestion normalizeExplicitUnit(String explicitUnitName, String explicitUnitSymbol) {
        String normalizedName = hasText(explicitUnitName)
                ? explicitUnitName.trim().toUpperCase(Locale.ENGLISH)
                : explicitUnitSymbol.trim().toUpperCase(Locale.ENGLISH);
        String normalizedSymbol = hasText(explicitUnitSymbol)
                ? explicitUnitSymbol.trim().toUpperCase(Locale.ENGLISH)
                : normalizedName;
        String normalizedCode = normalizedSymbol.replaceAll("[^A-Z0-9]+", "");
        if (normalizedCode.isBlank()) {
            normalizedCode = normalizedName.replaceAll("[^A-Z0-9]+", "");
        }

        boolean loose = normalizedCode.equals("PCS") || normalizedCode.equals("ML") || normalizedCode.equals("GM");
        return new UnitSuggestion(normalizedCode, normalizedName, normalizedSymbol, loose, !loose);
    }

    private static boolean matchesUnit(UnitSuggestion unitSuggestion, String unitToken) {
        String normalizedToken = unitToken == null ? "" : unitToken.trim().toUpperCase(Locale.ENGLISH);
        if (normalizedToken.startsWith("TAB") || normalizedToken.startsWith("CAP") || normalizedToken.startsWith("PC")) {
            normalizedToken = "PCS";
        } else if (normalizedToken.equals("G")) {
            normalizedToken = "GM";
        }
        return normalizedToken.equals(unitSuggestion.unitCode())
                || normalizedToken.equals(unitSuggestion.unitName())
                || normalizedToken.equals(unitSuggestion.unitSymbol());
    }

    private static String normalizeContainer(String rawContainer) {
        if (rawContainer == null) {
            return "";
        }
        return rawContainer.trim().toUpperCase(Locale.ENGLISH);
    }

    private static String normalizeNetContent(String quantity, String unitToken) {
        if (!hasText(quantity)) {
            return null;
        }
        String cleanQuantity = new BigDecimal(quantity.trim()).stripTrailingZeros().toPlainString();
        String normalizedToken = unitToken == null ? "" : unitToken.trim().toUpperCase(Locale.ENGLISH);
        if (normalizedToken.isBlank()) {
            return cleanQuantity;
        }
        if (normalizedToken.startsWith("TAB") || normalizedToken.startsWith("CAP") || normalizedToken.startsWith("PC") || normalizedToken.startsWith("PIECE")) {
            return cleanQuantity;
        }
        if ("G".equals(normalizedToken)) {
            normalizedToken = "GM";
        }
        return cleanQuantity + " " + normalizedToken;
    }

    private static boolean containsAny(String text, String... needles) {
        for (String needle : needles) {
            if (text.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static String join(String... values) {
        StringBuilder sb = new StringBuilder();
        for (String value : values) {
            if (hasText(value)) {
                if (sb.length() > 0) {
                    sb.append(' ');
                }
                sb.append(value.trim());
            }
        }
        return sb.toString();
    }

    private static String upper(String value) {
        return value == null ? "" : value.toUpperCase(Locale.ENGLISH);
    }
}
