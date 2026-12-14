package com.saitech.pos.util;

import javafx.util.StringConverter;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class UiUtilAmountFormattingTest {

    @Test
    void testFormatAndRoundAmountUpToTwoDecimals() {
        assertEquals("0.00", UiUtil.formatAmount(null));
        assertEquals("120.50", UiUtil.formatAmount(new BigDecimal("120.5000")));
        assertEquals("123.46", UiUtil.formatAmount(new BigDecimal("123.4567")));
        assertEquals(new BigDecimal("99.99"), UiUtil.roundAmount(new BigDecimal("99.9949")));
    }

    @Test
    void testTwoDecimalStringConverterTruncatesDbScaleFourToTwoDecimals() {
        StringConverter<BigDecimal> converter = UiUtil.twoDecimalStringConverter();
        assertEquals("", converter.toString(null));
        assertEquals("250.00", converter.toString(new BigDecimal("250.0000")));
        assertEquals("18.75", converter.toString(new BigDecimal("18.7500")));

        assertEquals(new BigDecimal("49.99"), converter.fromString("49.994"));
        assertEquals(new BigDecimal("50.00"), converter.fromString("49.996"));
        assertEquals(new BigDecimal("0.00"), converter.fromString(""));
    }
}
