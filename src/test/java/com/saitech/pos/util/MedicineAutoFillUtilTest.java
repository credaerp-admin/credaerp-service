package com.saitech.pos.util;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class MedicineAutoFillUtilTest {

    @Test
    void suggestsTabletUnitForTabletStyleMedicines() {
        MedicineAutoFillUtil.UnitSuggestion suggestion =
                MedicineAutoFillUtil.suggestUnit(null, null, null, "DOLO 650 TABLET", "PARACETAMOL", null);

        assertNotNull(suggestion);
        assertEquals("TAB", suggestion.unitCode());
    }

    @Test
    void suggestsCapsuleUnitForCapsulesAndSoftgels() {
        MedicineAutoFillUtil.UnitSuggestion suggestion =
                MedicineAutoFillUtil.suggestUnit(null, null, null, "SYRA SOFTGEL CAPSULE", "RABEPREZOLE", null);

        assertNotNull(suggestion);
        assertEquals("CAP", suggestion.unitCode());
    }

    @Test
    void suggestsMlForLiquidPackLabels() {
        MedicineAutoFillUtil.UnitSuggestion suggestion =
                MedicineAutoFillUtil.suggestUnit(null, null, "60ML", "ASCORIL LS SYRUP", null, null);

        assertNotNull(suggestion);
        assertEquals("ML", suggestion.unitCode());
    }

    @Test
    void suggestsGramForOintmentsAndAvoidsSoftgels() {
        // Softgel check (should be CAP)
        MedicineAutoFillUtil.UnitSuggestion softgel =
                MedicineAutoFillUtil.suggestUnit(null, null, null, "SYRA SOFTGEL", null, null);
        assertEquals("CAP", softgel.unitCode());

        // Ointment check (should be GM)
        MedicineAutoFillUtil.UnitSuggestion ointment =
                MedicineAutoFillUtil.suggestUnit(null, null, null, "DICLOFENAC GEL", null, null);
        assertEquals("GM", ointment.unitCode());
    }

    @Test
    void suggestsPiecesForKitsAndInjections() {
        MedicineAutoFillUtil.UnitSuggestion injection =
                MedicineAutoFillUtil.suggestUnit(null, null, null, "CEFTRIAXONE INJECTION", null, null);
        assertEquals("PCS", injection.unitCode());

        MedicineAutoFillUtil.UnitSuggestion kit =
                MedicineAutoFillUtil.suggestUnit(null, null, null, "MTP KIT", null, null);
        assertEquals("PCS", kit.unitCode());
    }

    @Test
    void ignoresNonNumericPackLabelsForNetContent() {
        // Purely descriptive text like "CAPSULE" should be ignored
        assertNull(MedicineAutoFillUtil.chooseNetContent(null, "CAPSULE"));
        assertNull(MedicineAutoFillUtil.chooseNetContent(null, "STRIP"));
        
        // Text with digits (like "10 CAPSULES" or "10'S") should be kept
        assertEquals("10 CAPSULE", MedicineAutoFillUtil.chooseNetContent(null, "10 CAPSULE"));
        assertEquals("10'S", MedicineAutoFillUtil.chooseNetContent(null, "10's"));
    }
}
