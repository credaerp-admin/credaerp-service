package com.saitech.pos.util;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * BackgroundTaskManager manages a bounded internal task queue for non-critical side effects.
 * This ensures that if background tasks (like audit logging) spike, they don't 
 * exhaust system resources or create connection storms.
 * 
 * Uses a single-threaded executor to ensure sequential processing and low memory footprint
 * on resource-constrained hardware.
 */
public class BackgroundTaskManager {
    private static final Logger logger = LoggerFactory.getLogger(BackgroundTaskManager.class);
    
    // Bounded queue to prevent OOM if background tasks pile up
    private static final int QUEUE_CAPACITY = 5000;
    
    private static final ThreadPoolExecutor EXECUTOR = new ThreadPoolExecutor(
            1, // Core pool size
            1, // Max pool size (Sequential processing for side-effects)
            0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(QUEUE_CAPACITY),
            r -> {
                Thread t = new Thread(r, "SideEffect-Worker");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.DiscardOldestPolicy() // Discard oldest if queue full
    );

    private static final AtomicInteger TASK_COUNT = new AtomicInteger(0);

    /**
     * Submits a task for background execution.
     * The task will be wrapped with the current TenantContext.
     */
    public static void submit(Runnable task) {
        int tenantId = TenantContext.getCurrentTenantId();
        
        try {
            EXECUTOR.execute(() -> {
                TASK_COUNT.incrementAndGet();
                try {
                    TenantContext.runWithTenant(tenantId, task);
                } finally {
                    TASK_COUNT.decrementAndGet();
                }
            });
        } catch (Exception e) {
            logger.warn("Failed to submit background task to queue: {}", e.getMessage());
        }
    }

    public static int getPendingTaskCount() {
        return EXECUTOR.getQueue().size();
    }

    public static void shutdown() {
        logger.info("Shutting down BackgroundTaskManager...");
        EXECUTOR.shutdown();
        try {
            if (!EXECUTOR.awaitTermination(5, TimeUnit.SECONDS)) {
                EXECUTOR.shutdownNow();
            }
        } catch (InterruptedException e) {
            EXECUTOR.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
