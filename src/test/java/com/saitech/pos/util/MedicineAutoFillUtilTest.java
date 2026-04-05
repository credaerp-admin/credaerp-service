package com.saitech.pos.util;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class MedicineAutoFillUtilTest {

    @Test
    void suggestsPiecesForTabletStyleMedicines() {
        MedicineAutoFillUtil.UnitSuggestion suggestion =
                MedicineAutoFillUtil.suggestUnit(null, null, null, "DOLO 650 TABLET", "PARACETAMOL", null);

        assertNotNull(suggestion);
        assertEquals("PCS", suggestion.unitCode());
    }

    @Test
    void suggestsMlForLiquidPackLabels() {
        MedicineAutoFillUtil.UnitSuggestion suggestion =
                MedicineAutoFillUtil.suggestUnit(null, null, "60ML", "ASCORIL LS SYRUP", null, null);

        assertNotNull(suggestion);
        assertEquals("ML", suggestion.unitCode());
        assertEquals(new BigDecimal("60"), MedicineAutoFillUtil.suggestRatio("60ML", suggestion));
    }

    @Test
    void multipliesCompositePackRatios() {
        MedicineAutoFillUtil.UnitSuggestion suggestion =
                MedicineAutoFillUtil.suggestUnit(null, null, "10X10", "AMOXICILLIN TABLET", null, null);

        assertNotNull(suggestion);
        assertEquals(new BigDecimal("100"), MedicineAutoFillUtil.suggestRatio("10X10", suggestion));
    }

    @Test
    void returnsNullRatioWhenNoPackSignalExists() {
        assertNull(MedicineAutoFillUtil.suggestRatio(null, null));
    }

    @Test
    void parsesStripPackagingIntoStripUnitSinglePackAndTabletCount() {
        MedicineAutoFillUtil.UnitSuggestion suggestion =
                MedicineAutoFillUtil.suggestUnit(null, null, "strip of 10 tablets", "AZORAN TABLET", "AZATHIOPRINE (50MG)", null);

        assertNotNull(suggestion);
        assertEquals("STRIP", suggestion.unitCode());
        assertEquals(new BigDecimal("10"), MedicineAutoFillUtil.suggestRatio("strip of 10 tablets", suggestion));
        assertEquals("10", MedicineAutoFillUtil.chooseNetContent(null, "strip of 10 tablets"));
    }

    @Test
    void parsesBottlePackagingIntoBottleUnitSinglePackAndMlContent() {
        MedicineAutoFillUtil.UnitSuggestion suggestion =
                MedicineAutoFillUtil.suggestUnit(null, null, "bottle of 60 ml", "ASCORIL LS SYRUP", null, null);

        assertNotNull(suggestion);
        assertEquals("BOTTLE", suggestion.unitCode());
        assertEquals(new BigDecimal("60"), MedicineAutoFillUtil.suggestRatio("bottle of 60 ml", suggestion));
        assertEquals("60 ML", MedicineAutoFillUtil.chooseNetContent(null, "bottle of 60 ml"));
    }
}
