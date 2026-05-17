package com.saitech.pos.util;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * JUnit 5 Extension to automatically manage the ThreadLocal TenantContext during tests.
 * This ensures that tests don't leak tenant context into each other, resolving brittleness (R-3).
 * 
 * Usage:
 * @RegisterExtension
 * TestTenantContextRule tenantRule = new TestTenantContextRule(1);
 */
public class TestTenantContextRule implements BeforeEachCallback, AfterEachCallback {

    private final int tenantId;

    public TestTenantContextRule(int tenantId) {
        this.tenantId = tenantId;
    }

    public TestTenantContextRule() {
        this.tenantId = 1; // Default to tenant 1
    }

    @Override
    public void beforeEach(ExtensionContext context) throws Exception {
        TenantContext.setCurrentTenantId(this.tenantId);
    }

    @Override
    public void afterEach(ExtensionContext context) throws Exception {
        TenantContext.clear();
    }
}
