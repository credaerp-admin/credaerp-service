package com.saitech.pos.controller;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies back-dated billing date resolution and future-date guards in POSController.
 */
class POSBackdatedBillingTest {

    @Test
    void resolveBillingDateTime_nullOrToday_returnsToday() {
        LocalDate today = LocalDate.now();
        assertEquals(today, POSController.resolveBillingDateTime(null).toLocalDate());
        assertEquals(today, POSController.resolveBillingDateTime(today).toLocalDate());
    }

    @Test
    void resolveBillingDateTime_pastDate_returnsSelectedPastDate() {
        LocalDate yesterday = LocalDate.now().minusDays(1);
        LocalDateTime resolved = POSController.resolveBillingDateTime(yesterday);
        assertEquals(yesterday, resolved.toLocalDate());
    }

    @Test
    void resolveBillingDateTime_futureDate_throwsIllegalArgument() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        assertThrows(IllegalArgumentException.class,
                () -> POSController.resolveBillingDateTime(tomorrow));
    }
}
