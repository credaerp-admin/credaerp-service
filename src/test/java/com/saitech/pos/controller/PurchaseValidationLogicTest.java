package com.saitech.pos.controller;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PurchaseValidationLogicTest {

    @Test
    void rejectsSilentBadValues() {
        assertThrows(IllegalArgumentException.class,
                () -> PurchaseController.parseRequiredPositiveInt("0", "Quantity"));
        assertThrows(IllegalArgumentException.class,
                () -> PurchaseController.parseOptionalNonNegativeInt("-1", "Free quantity"));
        assertThrows(IllegalArgumentException.class,
                () -> PurchaseController.parseRequiredPositiveBigDecimal("0", "Purchase rate"));
        assertThrows(IllegalArgumentException.class,
                () -> PurchaseController.parseOptionalPercent("105", "Discount percent"));
        assertThrows(IllegalArgumentException.class,
                () -> PurchaseController.parseOptionalNonNegativeBigDecimal("-5", "CGST percent"));
    }

    @Test
    void acceptsValidValues() {
        assertEquals(10, PurchaseController.parseRequiredPositiveInt("10", "Quantity"));
        assertEquals(0, PurchaseController.parseOptionalNonNegativeInt("", "Free quantity"));
        assertEquals(new BigDecimal("10.50"),
                PurchaseController.parseRequiredPositiveBigDecimal("10.50", "Purchase rate"));
        assertEquals(new BigDecimal("18.00"),
                PurchaseController.parseOptionalPercent("18.00", "Discount percent"));
    }

    @Test
    void calculatesPurchaseRateFromMrpDiscount() {
        assertEquals(new BigDecimal("80.00"),
                PurchaseController.calculatePurchaseRateFromMrp(new BigDecimal("100.00"), new BigDecimal("20.00"), BigDecimal.ZERO));
        assertEquals(new BigDecimal("90.00"),
                PurchaseController.resolvePurchaseRate("", new BigDecimal("100.00"), new BigDecimal("10.00"), BigDecimal.ZERO));
        assertEquals(new BigDecimal("88.50"),
                PurchaseController.resolvePurchaseRate("88.50", new BigDecimal("100.00"), new BigDecimal("10.00"), BigDecimal.ZERO));
    }
}
