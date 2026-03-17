package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.math.RoundingMode;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PreciseTaxTest {

    @Test
    void testTaxPrecisionRounding() {
        // Test case: Base amount of 105.57 with 18% tax
        // 105.57 * 0.18 = 19.0026
        // Rounded to 2 digits: 19.00
        BigDecimal base = new BigDecimal("105.57");
        BigDecimal taxRate = new BigDecimal("18.00");
        BigDecimal taxAmount = base.multiply(taxRate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        
        assertEquals(new BigDecimal("19.00"), taxAmount);
    }

    @Test
    void testTaxPrecisionRoundingUp() {
        // Test case: Base amount of 105.59 with 18% tax
        // 105.59 * 0.18 = 19.0062
        // Rounded to 2 digits: 19.01
        BigDecimal base = new BigDecimal("105.59");
        BigDecimal taxRate = new BigDecimal("18.00");
        BigDecimal taxAmount = base.multiply(taxRate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        
        assertEquals(new BigDecimal("19.01"), taxAmount);
    }

    @Test
    void testTotalNetAmountPrecision() {
        // 105.59 + 19.01 = 124.60
        BigDecimal base = new BigDecimal("105.59");
        BigDecimal tax = new BigDecimal("19.01");
        BigDecimal net = base.add(tax);
        
        assertEquals(new BigDecimal("124.60"), net);
    }
}
