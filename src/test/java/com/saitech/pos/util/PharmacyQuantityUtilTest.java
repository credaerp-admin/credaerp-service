package com.saitech.pos.util;

import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemBatch;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    void wholeContainerGramAndMlItemsWithPcsOrNosRemainSingleContainer() {
        assertTrue(PharmacyQuantityUtil.isWholeContainerStock("PCS", "50 GM"));
        assertTrue(PharmacyQuantityUtil.isWholeContainerStock("NOS", "400 ML"));
        assertTrue(PharmacyQuantityUtil.isWholeContainerStock("PCS", "CREAM 30 GM"));
        assertFalse(Item.isLooseSaleEligible("PCS", "50 GM"));
        assertFalse(Item.isLooseSaleEligible("NOS", "400 ML"));

        assertEquals(BigDecimal.ONE, PharmacyQuantityUtil.effectiveStockMultiplier(new BigDecimal("50"), new BigDecimal("50"), "50 GM", "PCS"));
        assertEquals(BigDecimal.ONE, PharmacyQuantityUtil.effectiveStockMultiplier(null, new BigDecimal("50"), "50 GM", null));
        assertEquals(BigDecimal.ONE, PharmacyQuantityUtil.effectiveStockMultiplier(new BigDecimal("400"), BigDecimal.ONE, "400 ML", "NOS"));

        ItemBatch batch = new ItemBatch();
        batch.setNetContent("50 GM");
        batch.setUnitCode("PCS");
        batch.setPackSize(new BigDecimal("50"));
        assertEquals(BigDecimal.ONE, batch.getEffectivePackSize());

        ItemBatch rawBatch = new ItemBatch();
        rawBatch.setNetContent("50 GM");
        rawBatch.setUnitCode(null);
        rawBatch.setPackSize(null);
        assertEquals(BigDecimal.ONE, rawBatch.getEffectivePackSize());
    }

    @Test
    void discreteStripsAndDecimalUomsPreserveTheirMultipliers() {
        assertFalse(PharmacyQuantityUtil.isWholeContainerStock("PCS", "10 TABS"));
        assertTrue(Item.isLooseSaleEligible("PCS", "10 TABS"));
        assertEquals(new BigDecimal("10"), PharmacyQuantityUtil.effectiveStockMultiplier(null, BigDecimal.ONE, "10 TABS", "PCS"));

        ItemBatch stripBatch = new ItemBatch();
        stripBatch.setNetContent("1X15 CAPS");
        stripBatch.setUnitCode("STRIP");
        stripBatch.setPackSize(new BigDecimal("15"));
        assertEquals(new BigDecimal("15"), stripBatch.getEffectivePackSize());

        assertFalse(PharmacyQuantityUtil.isWholeContainerStock("KGS", "KGS"));
        assertEquals(new BigDecimal("1000"), PharmacyQuantityUtil.subUnitMultiplierForUom("KGS"));
        assertEquals(new BigDecimal("100"), PharmacyQuantityUtil.subUnitMultiplierForUom("MTR"));
        assertEquals(new BigDecimal("1000"), PharmacyQuantityUtil.subUnitMultiplierForUom("LTR"));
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
