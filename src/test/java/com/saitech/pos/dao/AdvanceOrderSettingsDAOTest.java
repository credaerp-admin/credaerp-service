package com.saitech.pos.dao;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AdvanceOrderSettingsDAOTest {

    @Test
    void normalizeAutoCancelUnpaidDaysKeepsValueWithinSupportedRange() {
        assertEquals(1, AdvanceOrderSettingsDAO.normalizeAutoCancelUnpaidDays(0));
        assertEquals(5, AdvanceOrderSettingsDAO.normalizeAutoCancelUnpaidDays(5));
        assertEquals(3650, AdvanceOrderSettingsDAO.normalizeAutoCancelUnpaidDays(5000));
    }
}
