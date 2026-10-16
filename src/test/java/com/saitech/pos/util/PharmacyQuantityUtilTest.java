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
    void computeStockUnitsKeepsDiscretePacksAsNetUnits() {
        assertEquals(14, PharmacyQuantityUtil.computeStockUnits(2, 0, 0, new BigDecimal("7"), "strip of 7 tablets", null));
        assertEquals(9, PharmacyQuantityUtil.computeStockUnits(1, 0, 2, new BigDecimal("7"), "strip of 7 tablets", null));
    }

    @Test
    void computeStockUnitsKeepsLiquidsAsContainerCount() {
        assertEquals(BigDecimal.ONE, PharmacyQuantityUtil.effectiveStockMultiplier(new BigDecimal("400"), BigDecimal.ONE, "400 ML", "ML"));
        assertEquals(2, PharmacyQuantityUtil.computeStockUnits(2, 0, 0, new BigDecimal("400"), "400 ML", "ML"));
    }

    @Test
    void strengthLabelsWithDiscreteCountsRemainNetUnits() {
        assertEquals(new BigDecimal("10"), PharmacyQuantityUtil.effectiveStockMultiplier(null, BigDecimal.ONE, "500 MG 10 TAB", null));
        assertEquals(20, PharmacyQuantityUtil.computeStockUnits(2, 0, 0, BigDecimal.ONE, "500 MG 10 TAB", null));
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
