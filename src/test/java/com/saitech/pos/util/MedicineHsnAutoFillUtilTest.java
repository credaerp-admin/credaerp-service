package com.saitech.pos.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MedicineHsnAutoFillUtilTest {

    @Test
    void preservesExistingEightDigitHsn() {
        assertEquals("30042099",
                MedicineHsnAutoFillUtil.suggestHsn("30042099", "allopathy", "azithromycin", "Azithral 500 Tablet"));
    }

    @Test
    void preservesExistingSixDigitHsn() {
        assertEquals("300420",
                MedicineHsnAutoFillUtil.suggestHsn("300420", "allopathy", "azithromycin", "Azithral 500 Tablet"));
    }

    @Test
    void mapsAntibioticFromIngredientKeyword() {
        assertEquals("30042099",
                MedicineHsnAutoFillUtil.suggestHsn("", "allopathy",
                        "AMOXYCILLIN (500MG) + CLAVULANIC ACID (125MG)",
                        "AUGMENTIN 625 DUO TABLET"));
    }

    @Test
    void mapsAnalgesicFromIngredientKeyword() {
        assertEquals("30049081",
                MedicineHsnAutoFillUtil.suggestHsn("", "allopathy",
                        "PARACETAMOL (650MG)", "DOLO 650 TABLET"));
    }

    @Test
    void mapsRespiratoryAheadOfAntihistamineForMixedRespiratoryComposition() {
        assertEquals("30049093",
                MedicineHsnAutoFillUtil.suggestHsn("", "allopathy",
                        "MONTELUKAST (10MG) + FEXOFENADINE (120MG)",
                        "ALLEGRA-M TABLET"));
    }

    @Test
    void mapsFromBusinessCategoryWhenCategoryIsExplicit() {
        assertEquals("30049074",
                MedicineHsnAutoFillUtil.suggestHsn("", "antihypertensive",
                        "UNRELATED COMPOSITION", "TEST ITEM"));
    }

    @Test
    void mapsImmunosuppressantFromIngredientKeyword() {
        assertEquals("30049099",
                MedicineHsnAutoFillUtil.suggestHsn("", "allopathy",
                        "AZATHIOPRINE (50MG)", "AZORAN TABLET"));
    }

    @Test
    void fallsBackToGeneralWhenNoRuleMatches() {
        assertEquals("30049099",
                MedicineHsnAutoFillUtil.suggestHsn("", "allopathy",
                        "UNKNOWN COMPOSITION", "UNKNOWN ITEM"));
    }
}
