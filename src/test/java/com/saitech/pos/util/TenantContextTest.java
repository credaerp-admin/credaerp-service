package com.saitech.pos.util;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TenantContextTest {

    @BeforeEach
    void setUp() {
        SessionManager.logout();
        TenantContext.clear();
    }

    @AfterEach
    void tearDown() {
        SessionManager.logout();
        TenantContext.clear();
    }

    @Test
    void missingTenantFailsClosed() {
        TenantContext.clear();
        assertThrows(IllegalStateException.class, TenantContext::getCurrentTenantId);
    }

    @Test
    void explicitTenantBindingIsReturned() {
        TenantContext.setCurrentTenantId(42);
        assertEquals(42, TenantContext.getCurrentTenantId());
    }

    @Test
    void scopedTenantOverridesSessionTenant() {
        TenantContext.setCurrentTenantId(7);
        TenantContext.runWithTenant(99, () -> assertEquals(99, TenantContext.getCurrentTenantId()));
        assertEquals(7, TenantContext.getCurrentTenantId());
    }
}
