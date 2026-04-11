package com.saitech.pos.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AdvanceOrderWorkflowUtil {

    private static final Pattern ORDER_ID_PATTERN =
            Pattern.compile("\\bAdvance Order ID\\s*:\\s*(\\d+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern ORDER_NO_PATTERN =
            Pattern.compile("\\bOrder No\\s*:\\s*([^|]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEGACY_ORDER_NO_PATTERN =
            Pattern.compile("\\bAdvance Order\\s*:\\s*([^|]+)", Pattern.CASE_INSENSITIVE);

    private AdvanceOrderWorkflowUtil() {
    }

    public static String formatHoldNotes(int orderId, String orderNo) {
        String normalizedOrderNo = orderNo != null ? orderNo.trim() : "";
        if (orderId <= 0 || normalizedOrderNo.isBlank()) {
            throw new IllegalArgumentException("Advance order reference requires both order ID and order number.");
        }
        return "Advance Order ID:" + orderId + " | Order No:" + normalizedOrderNo;
    }

    public static AdvanceOrderReference extractReference(String notes) {
        if (notes == null || notes.isBlank()) {
            return new AdvanceOrderReference(null, null);
        }

        Integer orderId = null;
        String orderNo = null;

        Matcher idMatcher = ORDER_ID_PATTERN.matcher(notes);
        if (idMatcher.find()) {
            orderId = Integer.parseInt(idMatcher.group(1));
        }

        Matcher orderNoMatcher = ORDER_NO_PATTERN.matcher(notes);
        if (orderNoMatcher.find()) {
            orderNo = sanitizeOrderNo(orderNoMatcher.group(1));
        } else {
            Matcher legacyMatcher = LEGACY_ORDER_NO_PATTERN.matcher(notes);
            if (legacyMatcher.find()) {
                orderNo = sanitizeOrderNo(legacyMatcher.group(1));
            }
        }

        return new AdvanceOrderReference(orderId, orderNo);
    }

    private static String sanitizeOrderNo(String rawValue) {
        if (rawValue == null) {
            return null;
        }
        String trimmed = rawValue.trim();
        return trimmed.isBlank() ? null : trimmed;
    }

    public record AdvanceOrderReference(Integer orderId, String orderNo) {
    }
}
