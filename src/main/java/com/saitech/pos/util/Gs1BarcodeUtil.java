package com.saitech.pos.util;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/** GS1 healthcare barcode helpers for GTIN, expiry and batch/lot data. */
public final class Gs1BarcodeUtil {
    private static final char FNC1 = 0x1D;
    private static final DateTimeFormatter GS1_DATE = DateTimeFormatter.ofPattern("yyMMdd");

    private Gs1BarcodeUtil() { }

    public record Parsed(String gtin, String batch, LocalDate expiry) { }

    /** Builds a GS1 element string: AI (01) GTIN + (17) expiry + (10) batch. */
    public static Optional<String> buildDataMatrixPayload(String barcode, String batch, String expiry) {
        String gtin = normalizeGtin(barcode);
        String lot = batch == null ? "" : batch.trim();
        LocalDate expiryDate = parseExpiry(expiry);
        if (gtin == null || lot.isEmpty() || expiryDate == null || lot.length() > 20) {
            return Optional.empty();
        }
        // AI 10 is variable-length and is last, so no separator is required.
        return Optional.of("01" + gtin + "17" + expiryDate.format(GS1_DATE) + "10" + lot);
    }

    /** Parses scanner output, accepting both raw GS1 strings and parenthesized HRI. */
    public static Optional<Parsed> parse(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String value = raw.trim();
        if (value.startsWith("]d2")) value = value.substring(3);

        String gtin;
        String expiryValue;
        String batch;
        int hri01 = value.indexOf("(01)");
        int hri17 = value.indexOf("(17)");
        int hri10 = value.indexOf("(10)");
        if (hri01 >= 0 && hri17 > hri01 && hri10 > hri17) {
            gtin = value.substring(hri01 + 4, hri01 + 18);
            expiryValue = value.substring(hri17 + 4, hri17 + 10);
            batch = value.substring(hri10 + 4).replace(String.valueOf(FNC1), "").trim();
        } else {
            // Fixed-length AIs make the raw element string deterministic.
            if (!value.startsWith("01") || value.length() < 24) return Optional.empty();
            gtin = value.substring(2, 16);
            if (!value.startsWith("17", 16)) return Optional.empty();
            expiryValue = value.substring(18, 24);
            if (!value.startsWith("10", 24)) return Optional.empty();
            batch = value.substring(26).split(String.valueOf(FNC1), 2)[0].trim();
        }

        try {
            LocalDate expiry = LocalDate.parse(expiryValue, GS1_DATE);
            if (batch.isEmpty()) return Optional.empty();
            return Optional.of(new Parsed(gtin, batch, expiry));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    public static String normalizeGtin(String barcode) {
        if (barcode == null) return null;
        String digits = barcode.trim();
        if (!digits.matches("\\d{8,14}")) return null;
        if (digits.length() > 14) return null;
        return "0".repeat(14 - digits.length()) + digits;
    }

    private static LocalDate parseExpiry(String value) {
        if (value == null || value.isBlank()) return null;
        String text = value.trim();
        try {
            if (text.matches("\\d{2}/\\d{2}")) {
                return YearMonth.parse(text, DateTimeFormatter.ofPattern("MM/yy")).atEndOfMonth();
            }
            return LocalDate.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
