package com.saitech.pos.util;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PharmacyQuantityUtilTest {

    @Test
    void computeNetQuantityUnitsUsesPackSizeForLooseUnits() {
        assertEquals(new BigDecimal("18.0000"), PharmacyQuantityUtil.computeNetQuantityUnits(1, 3, new BigDecimal("15")));
        assertEquals(new BigDecimal("30.0000"), PharmacyQuantityUtil.computeNetQuantityUnits(2, 0, new BigDecimal("15")));
    }

    @Test
    void calculateTotalValueUsesEffectivePackCountForLooseUnits() {
        BigDecimal packPrice = new BigDecimal("150");
        BigDecimal packSize = new BigDecimal("15");

        assertEquals(new BigDecimal("150.00"), PharmacyQuantityUtil.calculateTotalValue(packPrice, 1, 0, packSize));
        assertEquals(new BigDecimal("30.00"), PharmacyQuantityUtil.calculateTotalValue(packPrice, 0, 3, packSize));
        assertEquals(new BigDecimal("180.00"), PharmacyQuantityUtil.calculateTotalValue(packPrice, 1, 3, packSize));
    }
}
