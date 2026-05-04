package com.saitech.pos.util;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MedicineAutoFillUtil {
    private static final Pattern MULTIPACK_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*[xX*]\\s*(\\d+(?:\\.\\d+)?)");
    private static final Pattern SIMPLE_QUANTITY_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(ML|L|GM|G|KG|PCS|PC|TAB|TABS|TABLET|TABLETS|CAP|CAPS|CAPSULE|CAPSULES)");
    private static final Pattern CONTAINER_PATTERN = Pattern.compile(
            "\\b(STRIP|BOX|BOTTLE|VIAL|AMPOULE|AMP|SACHET|PACKET|PACK|KIT|TUBE)\\b(?:\\s+OF)?\\s*(\\d+(?:\\.\\d+)?)\\s*(ML|L|GM|G|KG|TABLETS?|TABS?|CAPSULES?|CAPS?|PCS?|PIECES?)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern REVERSE_CONTAINER_PATTERN = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)\\s*(ML|L|GM|G|KG|TABLETS?|TABS?|CAPSULES?|CAPS?|PCS?|PIECES?)\\s+(?:IN|OF|PER)\\s+(?:1\\s+)?\\b(STRIP|BOX|BOTTLE|VIAL|AMPOULE|AMP|SACHET|PACKET|PACK|KIT|TUBE)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern STRENGTH_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(MG|ML|G|GM|MCG|IU|%|W/V|V/V)\\b", Pattern.CASE_INSENSITIVE);

    private MedicineAutoFillUtil() {
    }

    public record UnitSuggestion(String unitCode, String unitName, String unitSymbol,
                                 boolean looseUnit, boolean packingUnit, String uqcCode) {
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
                case "STRIP" -> new UnitSuggestion("STRIP", "STRIP", "STRIP", false, true, "OTH");
                case "BOX" -> new UnitSuggestion("BOX", "BOX", "BOX", false, true, "BOX");
                case "BOTTLE" -> new UnitSuggestion("BOTTLE", "BOTTLE", "BTL", false, true, "BTL");
                case "VIAL", "AMPOULE", "AMP" -> new UnitSuggestion("VIAL", "VIAL", "VIAL", false, true, "VLS");
                case "SACHET", "PACKET", "PACK", "KIT" -> new UnitSuggestion("PCS", "PCS", "PCS", true, false, "PCS");
                default -> null;
            };
        }

        Matcher reverseMatcher = REVERSE_CONTAINER_PATTERN.matcher(packEvidence);
        if (reverseMatcher.find()) {
            return switch (normalizeContainer(reverseMatcher.group(3))) {
                case "STRIP" -> new UnitSuggestion("STRIP", "STRIP", "STRIP", false, true, "OTH");
                case "BOX" -> new UnitSuggestion("BOX", "BOX", "BOX", false, true, "BOX");
                case "BOTTLE" -> new UnitSuggestion("BOTTLE", "BOTTLE", "BTL", false, true, "BTL");
                case "VIAL", "AMPOULE", "AMP" -> new UnitSuggestion("VIAL", "VIAL", "VIAL", false, true, "VLS");
                case "SACHET", "PACKET", "PACK", "KIT" -> new UnitSuggestion("PCS", "PCS", "PCS", true, false, "PCS");
                default -> null;
            };
        }

        if (containsAny(descriptionEvidence, "TABLET", " TAB", "DT", "MD", "COATED")
                || containsAny(packEvidence, "TABLET", " TAB")) {
            return new UnitSuggestion("TAB", "TABLET", "TAB", true, false, "TBS");
        }

        if (containsAny(descriptionEvidence, "CAPSULE", " CAP", "SOFTGEL", "SOFGEL")
                || containsAny(packEvidence, "CAPSULE", " CAP")) {
            return new UnitSuggestion("CAP", "CAPSULE", "CAP", true, false, "CAP");
        }

        if (containsAny(packEvidence, "ML", "LITRE", "LITER") || containsAny(descriptionEvidence,
                "SYRUP", "SUSPENSION", "DROPS", "DROP", "LOTION", "SOLUTION", "MOUTHWASH", "LIQUID", "TONIC", "SUS", "SOLN", "INFUSION")) {
            return new UnitSuggestion("ML", "ML", "ML", true, false, "MLT");
        }

        if (containsAny(packEvidence, "GM", " KG", "G ")
                || containsAny(descriptionEvidence, "OINTMENT", "CREAM", "GEL", "PASTE", "POWDER", "DUSTING", "SUPPOSITORY")) {
            return new UnitSuggestion("GM", "GM", "GM", true, false, "GMS");
        }

        if (containsAny(descriptionEvidence, "INJECTION", "VIAL", "AMPOULE", "AMP", "RESPULE", "SACHET", "KIT", "PESSARY")) {
            return new UnitSuggestion("PCS", "PCS", "PCS", true, false, "PCS");
        }

        return null;
    }

    public static BigDecimal suggestRatio(String packSizeLabel, UnitSuggestion unitSuggestion) {
        // As per user requirement, Ratio (Pack Size) should almost always be 1 now, 
        // with the stocking multiplier being extracted from Net Content.
        return BigDecimal.ONE;
    }
    public static String chooseNetContent(String explicitNetContent, String packSizeLabel) {
        String candidate = null;
        if (hasText(explicitNetContent)) {
            candidate = explicitNetContent.trim();
        } else {
            candidate = extractNetContentFromPackLabel(packSizeLabel);
        }

        if (candidate == null && hasText(packSizeLabel) && containsDigit(packSizeLabel)) {
            candidate = packSizeLabel.trim();
        }

        if (candidate == null) return null;

        // 🟢 Fidelity Fix: Clean up "7 100 MG" -> "7" by stripping trailing strength 
        // if it's accidentally merged into the quantity field.
        if (candidate.contains(" ")) {
            String[] parts = candidate.split("\\s+");
            if (parts.length >= 2 && parts[0].matches("\\d+(?:\\.\\d+)?")) {
                String remaining = candidate.substring(parts[0].length()).trim().toUpperCase(Locale.ENGLISH);
                // If it matches strength pattern but NOT a volume/weight unit, strip it
                if (STRENGTH_PATTERN.matcher(remaining).find() && 
                    !remaining.contains("ML") && !remaining.contains("GM") && !remaining.equals("G")) {
                    candidate = parts[0];
                }
            }
        }

        // Final descriptive text filter
        if (!containsDigit(candidate)) {
            return null;
        }

        return candidate;
    }

    private static boolean containsDigit(String s) {
        for (char c : s.toCharArray()) {
            if (Character.isDigit(c)) return true;
        }
        return false;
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

        Matcher reverseMatcher = REVERSE_CONTAINER_PATTERN.matcher(normalized);
        if (reverseMatcher.find()) {
            return normalizeNetContent(reverseMatcher.group(1), reverseMatcher.group(2));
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
        return new UnitSuggestion(normalizedCode, normalizedName, normalizedSymbol, loose, !loose, "OTH");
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
        
        String trimmed = quantity.trim();
        // If it contains a space, take the first token (prevents "7 100 MG" issue)
        String firstToken = trimmed.contains(" ") ? trimmed.split("\\s+")[0] : trimmed;
        
        String cleanQuantity;
        try {
            // Attempt to clean up decimal notation (e.g. "10.0" -> "10")
            cleanQuantity = new BigDecimal(firstToken).stripTrailingZeros().toPlainString();
        } catch (Exception e) {
            cleanQuantity = firstToken; // Fallback if not a valid number
        }

        String normalizedToken = unitToken == null ? "" : unitToken.trim().toUpperCase(Locale.ENGLISH);
        if (normalizedToken.isBlank()) {
            return cleanQuantity;
        }

        // Countable items should NOT have the unit appended (e.g. "10" not "10 TABLETS")
        if (normalizedToken.startsWith("TAB") || normalizedToken.startsWith("CAP") || normalizedToken.startsWith("PC") 
                || normalizedToken.startsWith("PIECE") || normalizedToken.equals("STRIP") || normalizedToken.equals("BOX")) {
            return cleanQuantity;
        }

        if ("G".equals(normalizedToken)) {
            normalizedToken = "GM";
        }

        // For non-countables (liquids/powders), append unit if not already present in the quantity string
        if (!cleanQuantity.toUpperCase().contains(normalizedToken)) {
            return cleanQuantity + " " + normalizedToken;
        }
        return cleanQuantity;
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

    public static String suggestGenericFromBrand(String brandName) {
        if (!hasText(brandName)) return null;
        String upper = brandName.toUpperCase(Locale.ENGLISH);
        
        // High-confidence common mappings
        if (upper.contains("PARACETAMOL") || upper.contains("DOLO") || upper.contains("CALPOL") || upper.contains("PACIMOL") || upper.contains("P-650") || upper.contains("P 650")) 
            return "PARACETAMOL";
        if (upper.contains("AZITHROMYCIN") || upper.contains("AZITHRAL") || upper.contains("AZI") || upper.contains("AZEE"))
            return "AZITHROMYCIN";
        if (upper.contains("AMOXYCILLIN") || upper.contains("CLAV") || upper.contains("AUGMENTIN") || upper.contains("MOX") || upper.contains("MOXY"))
            return "AMOXYCILLIN + CLAVULANIC ACID";
        if (upper.contains("PANTOPRAZOLE") || upper.contains("PAN") || upper.contains("PANTOCID") || upper.contains("PANTODAC") || (upper.contains("PAN") && upper.contains("D")))
            return upper.contains(" D") ? "PANTOPRAZOLE + DOMPERIDONE" : "PANTOPRAZOLE";
        if (upper.contains("OMEPRAZOLE") || upper.contains("OMEE") || upper.contains("OMEO"))
            return upper.contains(" D") ? "OMEPRAZOLE + DOMPERIDONE" : "OMEPRAZOLE";
        if (upper.contains("DICLOFENAC") || upper.contains("Voveran") || upper.contains("Reactin"))
            return "DICLOFENAC";
        if (upper.contains("TELMISARTAN") || upper.contains("TELMA") || upper.contains("TELVAS"))
            return upper.contains(" AM") ? "TELMISARTAN + AMLODIPINE" : (upper.contains(" H") ? "TELMISARTAN + HYDROCHLOROTHIAZIDE" : "TELMISARTAN");
        if (upper.contains("AMBR") || upper.contains("GUAIPH") || upper.contains("TERB") || upper.contains("MENTHOL"))
            return "AMBROXOL + GUAIPHENESIN + TERBUTALINE + MENTHOL";
        if (upper.contains("PHENYLEPHRINE") || upper.contains("CETIRIZINE") || upper.contains("COUGH") || upper.contains("COLD"))
            return "PHENYLEPHRINE + CHLORPHENIRAMINE MALEATE + PARACETAMOL";
        if (upper.contains("TONOFERON"))
            return "COLLOIDAL IRON + VITAMIN B12 + FOLIC ACID";
        
        return null;
    }

    public static String extractStrength(String brandName) {
        if (!hasText(brandName)) return null;
        Matcher m = STRENGTH_PATTERN.matcher(brandName);
        if (m.find()) {
            return m.group(1).trim() + " " + m.group(2).trim().toUpperCase();
        }
        return null;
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
