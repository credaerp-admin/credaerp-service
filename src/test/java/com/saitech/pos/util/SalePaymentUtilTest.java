package com.saitech.pos.util;

import com.saitech.pos.model.SalePayment;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SalePaymentUtilTest {

    @Test
    void summarizeAndStatusSupportSplitTender() {
        List<SalePayment> payments = List.of(
                new SalePayment("Cash", new BigDecimal("120.00"), null, null, null),
                new SalePayment("Card", new BigDecimal("80.00"), null, null, null),
                new SalePayment("Credit", new BigDecimal("50.00"), null, null, null));

        assertEquals(new BigDecimal("250.00"), SalePaymentUtil.total(payments));
        assertTrue(SalePaymentUtil.isSplit(payments));
        assertEquals("Split", SalePaymentUtil.summaryMode(payments, "Cash"));
        assertEquals("Partial", SalePaymentUtil.determinePaymentStatus(payments, new BigDecimal("250.00")));
        assertEquals(new BigDecimal("50.00"), SalePaymentUtil.amountForMode(payments, "Credit"));
        assertEquals("Split: Cash Rs. 120.00 | Card Rs. 80.00 | Credit Rs. 50.00",
                SalePaymentUtil.summarize(payments, "Cash"));
    }

    @Test
    void normalizeDropsEmptyAndZeroLines() {
        List<SalePayment> payments = List.of(
                new SalePayment("Cash", new BigDecimal("0.00"), null, null, null),
                new SalePayment("UPI", new BigDecimal("300.00"), null, null, null),
                new SalePayment(" ", new BigDecimal("25.00"), null, null, null));

        List<SalePayment> normalized = SalePaymentUtil.normalize(payments);

        assertEquals(1, normalized.size());
        assertEquals("UPI", normalized.get(0).getPaymentMode());
        assertEquals(new BigDecimal("300.00"), normalized.get(0).getAmount());
        assertEquals("UPI Rs. 300.00", SalePaymentUtil.summarize(normalized, "Cash"));
        assertEquals("Paid", SalePaymentUtil.determinePaymentStatus(normalized, new BigDecimal("300.00")));
    }

    @Test
    void isAdvanceModeRecognizesAdvanceTokens() {
        assertTrue(SalePaymentUtil.isAdvanceMode("Advance"));
        assertTrue(SalePaymentUtil.isAdvanceMode("ADVANCE"));
        assertTrue(SalePaymentUtil.isAdvanceMode("ADVANCE_ORDER"));
        assertTrue(SalePaymentUtil.isAdvanceMode("advance order"));
        assertFalse(SalePaymentUtil.isAdvanceMode("Cash"));
        assertFalse(SalePaymentUtil.isAdvanceMode("Credit"));
        assertFalse(SalePaymentUtil.isAdvanceMode(""));
        assertFalse(SalePaymentUtil.isAdvanceMode(null));
    }
}
