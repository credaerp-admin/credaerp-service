package com.saitech.pos.util.print;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

final class GstInvoiceSupport {
    private static final DateTimeFormatter DATE_TIME_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a");
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final DateTimeFormatter EXPIRY_FORMAT = DateTimeFormatter.ofPattern("MM/yy");
    private static final String[] SMALL = {
            "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
            "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen",
            "Seventeen", "Eighteen", "Nineteen"
    };
    private static final String[] TENS = {
            "", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"
    };

    private GstInvoiceSupport() {
    }

    static String safe(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    static BigDecimal amount(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    static String currency(BigDecimal value) {
        BigDecimal safeValue = amount(value);
        return String.format("%,.2f", safeValue);
    }

    static String currencyHtml(BigDecimal value) {
        return String.format("%,.2f", amount(value));
    }

    static String formatDateTime(LocalDateTime value) {
        return value == null ? "-" : value.format(DATE_TIME_FORMAT);
    }

    static String formatDate(LocalDate value) {
        return value == null ? "-" : value.format(DATE_FORMAT);
    }

    static String formatExpiry(LocalDate value) {
        return value == null ? "-" : value.format(EXPIRY_FORMAT);
    }

    static String html(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    static String amountInWords(BigDecimal amount) {
        long rounded = amount(amount).setScale(0, RoundingMode.HALF_UP).longValue();
        if (rounded == 0) {
            return "Rupees Zero Only";
        }
        return "Rupees " + toIndianWords(rounded).trim() + " Only";
    }

    private static String toIndianWords(long number) {
        if (number == 0) {
            return "Zero";
        }

        List<String> parts = new ArrayList<>();
        appendChunk(parts, number / 10000000, "Crore");
        number %= 10000000;
        appendChunk(parts, number / 100000, "Lakh");
        number %= 100000;
        appendChunk(parts, number / 1000, "Thousand");
        number %= 1000;
        if (number >= 100) {
            parts.add(SMALL[(int) (number / 100)] + " Hundred");
            number %= 100;
        }
        if (number > 0) {
            parts.add(twoDigits((int) number));
        }
        return String.join(" ", parts);
    }

    private static void appendChunk(List<String> parts, long value, String suffix) {
        if (value <= 0) {
            return;
        }
        parts.add(twoDigits((int) value) + " " + suffix);
    }

    private static String twoDigits(int value) {
        if (value < 20) {
            return SMALL[value];
        }
        if (value < 100) {
            return TENS[value / 10] + (value % 10 == 0 ? "" : " " + SMALL[value % 10]);
        }
        return String.valueOf(value);
    }
}
