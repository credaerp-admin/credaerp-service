package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class TenantContextTest {
    @Test
    public void testTenantContext() {
        TenantContext.setCurrentTenantId(1);
        assertEquals(1, TenantContext.getCurrentTenantId());
        
        TenantContext.clear();
        // After clear, it should return default value 1 (ThreadLocal initialValue)
        assertEquals(1, TenantContext.getCurrentTenantId());
    }
}
