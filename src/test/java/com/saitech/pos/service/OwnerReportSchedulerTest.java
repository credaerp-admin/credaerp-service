package com.saitech.pos.service;

import static org.junit.jupiter.api.Assertions.*;

import com.saitech.pos.util.Constants;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OwnerReportSchedulerTest {

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        OwnerReportScheduler.stop();
    }

    @AfterEach
    void tearDown() {
        OwnerReportScheduler.stop();
        System.clearProperty("owner.report.enabled");
        TenantContext.clear();
    }

    @Test
    void schedulerDoesNotCrashWhenStartedWithoutActiveTenantOrDisabled() {
        System.setProperty("owner.report.enabled", "false");
        assertDoesNotThrow(() -> OwnerReportScheduler.start());
        assertDoesNotThrow(() -> OwnerReportScheduler.restart());
        assertDoesNotThrow(() -> OwnerReportScheduler.stop());
    }

    @Test
    void runWithTenantSupplierAndCallableWorkCorrectly() throws Exception {
        int expectedTenant = 42;
        String result = TenantContext.runWithTenant(expectedTenant, () -> {
            assertEquals(expectedTenant, TenantContext.getCurrentTenantId());
            return "SUCCESS";
        });
        assertEquals("SUCCESS", result);

        Integer callableResult = TenantContext.runWithTenantCallable(expectedTenant, () -> {
            assertEquals(expectedTenant, TenantContext.getCurrentTenantId());
            return 999;
        });
        assertEquals(999, callableResult);
    }
}
