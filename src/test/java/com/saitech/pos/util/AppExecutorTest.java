package com.saitech.pos.util;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppExecutorTest {

    @Test
    void executeWorksAfterExecutorRestart() throws Exception {
        AppExecutor.shutdown();

        TenantContext.setCurrentTenantId(7);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger tenantSeen = new AtomicInteger();

        AppExecutor.execute(() -> {
            tenantSeen.set(TenantContext.getCurrentTenantId());
            latch.countDown();
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertEquals(7, tenantSeen.get());
        AppExecutor.shutdown();
        TenantContext.clear();
    }

    @Test
    void executePropagatesTenantContextToWorkerThread() throws Exception {
        TenantContext.setCurrentTenantId(42);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger tenantSeen = new AtomicInteger();

        AppExecutor.execute(() -> {
            tenantSeen.set(TenantContext.getCurrentTenantId());
            latch.countDown();
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertEquals(42, tenantSeen.get());
        assertEquals(42, TenantContext.getCurrentTenantId());
        TenantContext.clear();
    }
}
