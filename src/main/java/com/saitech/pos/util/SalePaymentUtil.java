package com.saitech.pos.util;

import com.saitech.pos.model.SalePayment;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

public final class SalePaymentUtil {
    public static final String MODE_ADVANCE = "Advance";

    private SalePaymentUtil() {
    }

    public static List<SalePayment> normalize(List<SalePayment> payments) {
        List<SalePayment> normalized = new ArrayList<>();
        if (payments == null) {
            return normalized;
        }
        for (SalePayment payment : payments) {
            if (payment == null || payment.getPaymentMode() == null || payment.getPaymentMode().isBlank()) {
                continue;
            }
            BigDecimal amount = zero(payment.getAmount());
            if (amount.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            normalized.add(new SalePayment(
                    payment.getPaymentMode().trim(),
                    amount,
                    payment.getTransactionId(),
                    payment.getTerminalId(),
                    payment.getPaymentResponse()));
        }
        return normalized;
    }

    public static BigDecimal total(List<SalePayment> payments) {
        return normalize(payments).stream()
                .map(SalePayment::getAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public static BigDecimal amountForMode(List<SalePayment> payments, String mode) {
        if (mode == null || mode.isBlank()) {
            return BigDecimal.ZERO;
        }
        return normalize(payments).stream()
                .filter(payment -> mode.equalsIgnoreCase(payment.getPaymentMode()))
                .map(SalePayment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public static boolean hasMode(List<SalePayment> payments, String mode) {
        return amountForMode(payments, mode).compareTo(BigDecimal.ZERO) > 0;
    }

    public static boolean isAdvanceMode(String mode) {
        if (mode == null) {
            return false;
        }
        String normalized = mode.trim().replace(' ', '_').toUpperCase(Locale.ROOT);
        return "ADVANCE".equals(normalized) || "ADVANCE_ORDER".equals(normalized);
    }

    public static boolean isSplit(List<SalePayment> payments) {
        return normalize(payments).size() > 1;
    }

    public static String summarize(List<SalePayment> payments, String fallbackMode) {
        List<SalePayment> normalized = normalize(payments);
        if (normalized.isEmpty()) {
            return fallbackMode != null && !fallbackMode.isBlank() ? fallbackMode : "Cash";
        }
        if (normalized.size() == 1) {
            SalePayment payment = normalized.get(0);
            return payment.getPaymentMode() + " Rs. " + formatAmount(payment.getAmount());
        }
        return normalized.stream()
                .map(payment -> payment.getPaymentMode() + " Rs. " + formatAmount(payment.getAmount()))
                .collect(Collectors.joining(" | ", "Split: ", ""));
    }

    public static String summaryMode(List<SalePayment> payments, String fallbackMode) {
        List<SalePayment> normalized = normalize(payments);
        if (normalized.isEmpty()) {
            return fallbackMode != null && !fallbackMode.isBlank() ? fallbackMode : "Cash";
        }
        if (normalized.size() == 1) {
            return normalized.get(0).getPaymentMode();
        }
        return "Split";
    }

    public static String determinePaymentStatus(List<SalePayment> payments, BigDecimal netAmount) {
        BigDecimal net = zero(netAmount);
        if (net.compareTo(BigDecimal.ZERO) <= 0) {
            return "Paid";
        }

        BigDecimal creditAmount = amountForMode(payments, "Credit");
        if (creditAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return "Paid";
        }
        if (creditAmount.compareTo(net) >= 0) {
            return "Pending";
        }
        return "Partial";
    }

    public static BigDecimal zero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private static String formatAmount(BigDecimal amount) {
        return String.format(Locale.US, "%.2f", zero(amount));
    }
}
