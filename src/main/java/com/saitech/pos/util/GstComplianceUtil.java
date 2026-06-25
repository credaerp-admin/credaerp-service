package com.saitech.pos.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Locale;
import java.util.regex.Pattern;

public final class GstComplianceUtil {
    public static final String SUPPLY_CATEGORY_TAXABLE = "TAXABLE";
    public static final String SUPPLY_CATEGORY_NIL_RATED = "NIL_RATED";
    public static final String SUPPLY_CATEGORY_EXEMPT = "EXEMPT";
    public static final String SUPPLY_CATEGORY_NON_GST = "NON_GST";

    public static final String REGISTRATION_REGISTERED = "REGISTERED";
    public static final String REGISTRATION_UNREGISTERED = "UNREGISTERED";
    public static final String REGISTRATION_COMPOSITION = "COMPOSITION";
    public static final String REGISTRATION_SEZ = "SEZ";
    public static final String REGISTRATION_CONSUMER = "CONSUMER";

    private static final Pattern GSTIN_PATTERN = Pattern.compile(
            "^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$"
    );
    private static final Pattern HSN_PATTERN = Pattern.compile("^[0-9]{4}([0-9]{2})?([0-9]{2})?$");
    private static final Pattern STATE_CODE_PATTERN = Pattern.compile("^[0-9]{2}$");
    private static final DateTimeFormatter FILING_PERIOD_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final Map<String, String> STATE_CODE_TO_NAME = Map.ofEntries(
            Map.entry("01", "Jammu & Kashmir"),
            Map.entry("02", "Himachal Pradesh"),
            Map.entry("03", "Punjab"),
            Map.entry("04", "Chandigarh"),
            Map.entry("05", "Uttarakhand"),
            Map.entry("06", "Haryana"),
            Map.entry("07", "Delhi"),
            Map.entry("08", "Rajasthan"),
            Map.entry("09", "Uttar Pradesh"),
            Map.entry("10", "Bihar"),
            Map.entry("11", "Sikkim"),
            Map.entry("12", "Arunachal Pradesh"),
            Map.entry("13", "Nagaland"),
            Map.entry("14", "Manipur"),
            Map.entry("15", "Mizoram"),
            Map.entry("16", "Tripura"),
            Map.entry("17", "Meghalaya"),
            Map.entry("18", "Assam"),
            Map.entry("19", "West Bengal"),
            Map.entry("20", "Jharkhand"),
            Map.entry("21", "Odisha"),
            Map.entry("22", "Chhattisgarh"),
            Map.entry("23", "Madhya Pradesh"),
            Map.entry("24", "Gujarat"),
            Map.entry("25", "Daman & Diu"),
            Map.entry("26", "Dadra & Nagar Haveli"),
            Map.entry("27", "Maharashtra"),
            Map.entry("28", "Andhra Pradesh"),
            Map.entry("29", "Karnataka"),
            Map.entry("30", "Goa"),
            Map.entry("31", "Lakshadweep"),
            Map.entry("32", "Kerala"),
            Map.entry("33", "Tamil Nadu"),
            Map.entry("34", "Puducherry"),
            Map.entry("35", "Andaman & Nicobar Islands"),
            Map.entry("36", "Telangana"),
            Map.entry("37", "Andhra Pradesh (New)"),
            Map.entry("38", "Ladakh"),
            Map.entry("97", "Other Territory"),
            Map.entry("99", "Other Country")
    );

    private GstComplianceUtil() {
    }

    public static String normalizeGstin(String gstin) {
        if (gstin == null) {
            return "";
        }
        return gstin.trim().toUpperCase(Locale.ROOT);
    }

    public static boolean isValidOptionalGstin(String gstin) {
        String normalized = normalizeGstin(gstin);
        if (normalized.isEmpty()) {
            return true;
        }
        if (!GSTIN_PATTERN.matcher(normalized).matches()) {
            return false;
        }
        return verifyGstinChecksum(normalized);
    }

    /**
     * Validates GSTIN format (strict - must be non-empty and match pattern).
     */
    public static boolean isValidGstin(String gstin) {
        String normalized = normalizeGstin(gstin);
        if (normalized.isEmpty()) {
            return false;
        }
        return GSTIN_PATTERN.matcher(normalized).matches();
    }

    public static boolean isValidHsn(String hsn) {
        if (hsn == null) return false;
        String trimmed = hsn.trim();
        return HSN_PATTERN.matcher(trimmed).matches();
    }

    /**
     * Verify GSTIN checksum using Luhn mod 36 variant.
     */
    public static boolean verifyGstinChecksum(String gstin) {
        try {
            char[] chars = gstin.toCharArray();
            int total = 0;
            int multiplier;
            for (int i = 0; i < 14; i++) {
                int val = getCharValue(chars[i]);
                multiplier = (i % 2 == 0) ? 1 : 2;
                int product = val * multiplier;
                total += (product / 36) + (product % 36);
            }
            int checkCode = (36 - (total % 36)) % 36;
            char expectedCheckChar = getCharFromValue(checkCode);
            return expectedCheckChar == chars[14];
        } catch (Exception e) {
            return false;
        }
    }

    private static int getCharValue(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'A' && c <= 'Z') return c - 'A' + 10;
        throw new IllegalArgumentException("Invalid character in GSTIN: " + c);
    }

    private static char getCharFromValue(int val) {
        if (val >= 0 && val <= 9) return (char) (val + '0');
        if (val >= 10 && val <= 35) return (char) (val - 10 + 'A');
        throw new IllegalArgumentException("Invalid value for GSTIN char: " + val);
    }

    public static String extractStateCodeFromGstin(String gstin) {
        String normalized = normalizeGstin(gstin);
        if (!GSTIN_PATTERN.matcher(normalized).matches()) {
            return "";
        }
        return normalized.substring(0, 2);
    }

    public static String normalizeStateCode(String stateCode) {
        if (stateCode == null) {
            return "";
        }
        String normalized = stateCode.trim();
        if (normalized.length() == 1 && Character.isDigit(normalized.charAt(0))) {
            normalized = "0" + normalized;
        }
        return normalized;
    }

    public static boolean isValidOptionalStateCode(String stateCode) {
        String normalized = normalizeStateCode(stateCode);
        return normalized.isEmpty() || STATE_CODE_PATTERN.matcher(normalized).matches();
    }

    /**
     * Format "Place of Supply" in a portal/offline-tool friendly string: "State Name - 27".
     * Falls back to just the 2-digit code if the name isn't known.
     */
    public static String formatPlaceOfSupply(String stateCode) {
        String normalized = normalizeStateCode(stateCode);
        if (normalized.isEmpty()) {
            return "";
        }
        String name = STATE_CODE_TO_NAME.get(normalized);
        return name != null ? (name + " (" + normalized + ")") : normalized;
    }

    public static String resolveRegistrationType(String requestedType, String gstin) {
        String normalizedType = requestedType == null ? "" : requestedType.trim().toUpperCase(Locale.ROOT);
        String normalizedGstin = normalizeGstin(gstin);
        if (!normalizedGstin.isEmpty()) {
            if (REGISTRATION_COMPOSITION.equals(normalizedType) || REGISTRATION_SEZ.equals(normalizedType)) {
                return normalizedType;
            }
            return REGISTRATION_REGISTERED;
        }
        if (REGISTRATION_CONSUMER.equals(normalizedType)) {
            return REGISTRATION_CONSUMER;
        }
        return REGISTRATION_UNREGISTERED;
    }

    public static String resolveLegalName(String legalName, String displayName) {
        String normalized = trimToEmpty(legalName);
        if (!normalized.isEmpty()) {
            return normalized;
        }
        return trimToEmpty(displayName);
    }

    public static String resolvePlaceOfSupplyStateCode(String explicitStateCode, String gstin, String fallbackStateCode) {
        String fromExplicit = normalizeStateCode(explicitStateCode);
        if (STATE_CODE_PATTERN.matcher(fromExplicit).matches()) {
            return fromExplicit;
        }
        String fromGstin = extractStateCodeFromGstin(gstin);
        if (!fromGstin.isEmpty()) {
            return fromGstin;
        }
        String fromFallback = normalizeStateCode(fallbackStateCode);
        return STATE_CODE_PATTERN.matcher(fromFallback).matches() ? fromFallback : "";
    }

    public static String deriveSupplyType(String customerGstin) {
        return normalizeGstin(customerGstin).isEmpty() ? "B2C" : "B2B";
    }

    public static String deriveFilingPeriod(LocalDate invoiceDate) {
        return invoiceDate == null ? "" : invoiceDate.format(FILING_PERIOD_FORMATTER);
    }

    public static String deriveFilingPeriod(LocalDateTime invoiceDateTime) {
        return invoiceDateTime == null ? "" : invoiceDateTime.toLocalDate().format(FILING_PERIOD_FORMATTER);
    }

    public static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    public static String resolveSupplyCategory(String requestedCategory) {
        String normalized = trimToEmpty(requestedCategory).toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case SUPPLY_CATEGORY_NIL_RATED, SUPPLY_CATEGORY_EXEMPT, SUPPLY_CATEGORY_NON_GST -> normalized;
            default -> SUPPLY_CATEGORY_TAXABLE;
        };
    }

    public static String cleanPhoneNumber(String phone) {
        if (phone == null) {
            return "";
        }
        // Remove all non-digit characters
        String digits = phone.replaceAll("\\D", "");
        // If it starts with 91 and has 12 digits, take the last 10 digits
        if (digits.length() == 12 && digits.startsWith("91")) {
            return digits.substring(2);
        }
        // If it starts with 0 and has 11 digits, take the last 10 digits
        if (digits.length() == 11 && digits.startsWith("0")) {
            return digits.substring(1);
        }
        // If it's longer than 10 digits, try to extract the last 10 digits
        if (digits.length() > 10) {
            return digits.substring(digits.length() - 10);
        }
        return digits;
    }
}
