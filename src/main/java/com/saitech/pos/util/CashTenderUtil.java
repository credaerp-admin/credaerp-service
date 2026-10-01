package com.saitech.pos.util;

import com.saitech.pos.model.SalePayment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Pure cash-tender calculations shared by POS validation and persistence. */
public final class CashTenderUtil {
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private CashTenderUtil() {
    }

    public record Result(BigDecimal cashDue, BigDecimal cashReceived, BigDecimal changeDue) {
        public boolean hasCash() {
            return cashDue.compareTo(BigDecimal.ZERO) > 0;
        }

        public boolean isSufficient() {
            return !hasCash() ? cashReceived.compareTo(BigDecimal.ZERO) == 0
                    : cashReceived.compareTo(cashDue) >= 0;
        }
    }

    public static Result calculate(List<SalePayment> payments, BigDecimal cashReceived) {
        BigDecimal cashDue = SalePaymentUtil.amountForMode(payments, "Cash").setScale(2, RoundingMode.HALF_UP);
        BigDecimal received = money(cashReceived);
        BigDecimal change = received.subtract(cashDue).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        return new Result(cashDue, received, change);
    }

    public static String validationMessage(Result result) {
        if (result.hasCash() && result.cashReceived().compareTo(result.cashDue()) < 0) {
            return String.format("Cash received must be at least Rs. %,.2f. Short by Rs. %,.2f.",
                    result.cashDue(), result.cashDue().subtract(result.cashReceived()));
        }
        if (!result.hasCash() && result.cashReceived().compareTo(BigDecimal.ZERO) > 0) {
            return "Cash received can only be entered when Cash is part of the tender.";
        }
        return null;
    }

    public static BigDecimal money(BigDecimal value) {
        if (value == null || value.compareTo(BigDecimal.ZERO) < 0) {
            return ZERO;
        }
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
