package com.saitech.pos.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TaxCalculationServiceTest {

    private final TaxCalculationService taxService = new TaxCalculationService();

    @BeforeEach
    void setUp() {
        com.saitech.pos.util.TenantContext.setCurrentTenantId(1);
    }

    @Test
    void testIntraStateExclusive() {
        // Base: 100, Rate: 12%, Intra-state (CGST=6, SGST=6)
        TaxCalculationService.TaxBreakdown result = taxService.calculate(
                new BigDecimal("100.00"), new BigDecimal("12.00"), false, false);

        assertEquals(new BigDecimal("100.00"), result.getTaxableValue());
        assertEquals(new BigDecimal("12.00"), result.getTotalTax());
        assertEquals(new BigDecimal("6.00"), result.getCgst());
        assertEquals(new BigDecimal("6.00"), result.getSgst());
        assertEquals(BigDecimal.ZERO, result.getIgst());
        assertEquals(0, result.getCessAmount().compareTo(BigDecimal.ZERO));
        assertEquals(new BigDecimal("112.00"), result.getNetAmount());
    }

    @Test
    void testInterStateExclusive() {
        // Base: 100, Rate: 18%, Inter-state (IGST=18)
        TaxCalculationService.TaxBreakdown result = taxService.calculate(
                new BigDecimal("100.00"), new BigDecimal("18.00"), true, false);

        assertEquals(new BigDecimal("100.00"), result.getTaxableValue());
        assertEquals(new BigDecimal("18.00"), result.getTotalTax());
        assertEquals(BigDecimal.ZERO, result.getCgst());
        assertEquals(BigDecimal.ZERO, result.getSgst());
        assertEquals(new BigDecimal("18.00"), result.getIgst());
        assertEquals(0, result.getCessAmount().compareTo(BigDecimal.ZERO));
        assertEquals(new BigDecimal("118.00"), result.getNetAmount());
    }

    @Test
    void testIntraStateInclusive() {
        // MRP: 112, Rate: 12%, Intra-state
        // Taxable: 112 / 1.12 = 100.00
        // Total Tax: 12.00 -> CGST=6, SGST=6
        TaxCalculationService.TaxBreakdown result = taxService.calculate(
                new BigDecimal("112.00"), new BigDecimal("12.00"), false, true);

        assertEquals(new BigDecimal("100.00"), result.getTaxableValue());
        assertEquals(new BigDecimal("12.00"), result.getTotalTax());
        assertEquals(new BigDecimal("6.00"), result.getCgst());
        assertEquals(new BigDecimal("6.00"), result.getSgst());
        assertEquals(BigDecimal.ZERO, result.getIgst());
        assertEquals(0, result.getCessAmount().compareTo(BigDecimal.ZERO));
        assertEquals(new BigDecimal("112.00"), result.getNetAmount());
    }

    @Test
    void testInterStateInclusive() {
        // MRP: 118, Rate: 18%, Inter-state
        // Taxable: 118 / 1.18 = 100.00
        // Total Tax: 18.00 -> IGST=18
        TaxCalculationService.TaxBreakdown result = taxService.calculate(
                new BigDecimal("118.00"), new BigDecimal("18.00"), true, true);

        assertEquals(new BigDecimal("100.00"), result.getTaxableValue());
        assertEquals(new BigDecimal("18.00"), result.getTotalTax());
        assertEquals(BigDecimal.ZERO, result.getCgst());
        assertEquals(BigDecimal.ZERO, result.getSgst());
        assertEquals(new BigDecimal("18.00"), result.getIgst());
        assertEquals(0, result.getCessAmount().compareTo(BigDecimal.ZERO));
        assertEquals(new BigDecimal("118.00"), result.getNetAmount());
    }

    @Test
    void testRoundingResidualAdjustment() {
        // Base: 105.57, Rate: 18%, Intra-state
        // Total Tax: 105.57 * 18% = 19.0026 -> 19.00
        TaxCalculationService.TaxBreakdown result = taxService.calculate(
                new BigDecimal("105.57"), new BigDecimal("18.00"), false, false);

        assertEquals(new BigDecimal("105.57"), result.getTaxableValue());
        assertEquals(new BigDecimal("19.00"), result.getTotalTax());
        assertEquals(new BigDecimal("9.50"), result.getCgst());
        assertEquals(new BigDecimal("9.50"), result.getSgst());
        assertEquals(BigDecimal.ZERO, result.getIgst());
        assertEquals(0, result.getCessAmount().compareTo(BigDecimal.ZERO));
        assertEquals(new BigDecimal("124.57"), result.getNetAmount());
    }

    @Test
    void testRoundingOddTaxAmount() {
        TaxCalculationService.TaxBreakdown result = taxService.calculate(
                new BigDecimal("33.33"), new BigDecimal("5.00"), false, false);

        assertEquals(new BigDecimal("33.33"), result.getTaxableValue());
        assertEquals(new BigDecimal("1.66"), result.getTotalTax());
        assertEquals(new BigDecimal("0.83"), result.getCgst());
        assertEquals(new BigDecimal("0.83"), result.getSgst());
        assertEquals(BigDecimal.ZERO, result.getIgst());
        assertEquals(0, result.getCessAmount().compareTo(BigDecimal.ZERO));
        assertEquals(new BigDecimal("34.99"), result.getNetAmount());
    }

    @Test
    void testExclusiveWithCess() {
        TaxCalculationService.TaxBreakdown result = taxService.calculate(
                new BigDecimal("100.00"), new BigDecimal("12.00"), false, false,
                new BigDecimal("1.00"));
        assertEquals(new BigDecimal("100.00"), result.getTaxableValue());
        assertEquals(new BigDecimal("1.00"), result.getCessAmount());
        assertEquals(new BigDecimal("113.00"), result.getNetAmount());
    }
}
