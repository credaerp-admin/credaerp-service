package com.saitech.pos.util;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class OwnerReportSettingsTest {
    @Test void recipientsUseValidDistinctAddresses() {
        System.setProperty("owner.report.recipient", "owner@example.com, owner@example.com, bad-address");
        try { assertEquals(java.util.List.of("owner@example.com"), OwnerReportSettings.recipients("fallback@example.com")); }
        finally { System.clearProperty("owner.report.recipient"); }
    }
    @Test void retryDelayIsBounded() {
        assertEquals(Duration.ofMinutes(2), OwnerReportSettings.retryDelay(1));
        assertEquals(Duration.ofMinutes(60), OwnerReportSettings.retryDelay(99));
    }
}
