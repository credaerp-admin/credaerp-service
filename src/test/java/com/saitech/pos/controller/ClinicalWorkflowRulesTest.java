package com.saitech.pos.controller;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ClinicalWorkflowRulesTest {

    @Test
    void rejectsMissingDateRange() {
        assertEquals("Please select both start and end dates.",
                ClinicalController.validateDateRange(LocalDate.now(), null));
    }

    @Test
    void rejectsStartDateAfterEndDate() {
        assertEquals("Start date cannot be after end date.",
                ClinicalController.validateDateRange(LocalDate.of(2026, 3, 31), LocalDate.of(2026, 3, 1)));
    }

    @Test
    void acceptsValidDateRange() {
        assertNull(ClinicalController.validateDateRange(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31)));
    }
}
