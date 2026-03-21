package com.saitech.pos.util;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Centralized executor service for running background tasks.
 * Prevents thread exhaustion and simplifies thread management.
 */
public class AppExecutor {
    private static final Logger logger = LoggerFactory.getLogger(AppExecutor.class);
    
    // Fixed thread pool based on available processors
    private static final int THREAD_POOL_SIZE = Runtime.getRuntime().availableProcessors() * 2;
    private static final ExecutorService executor;

    static {
        logger.info("Initializing AppExecutor with pool size: {}", THREAD_POOL_SIZE);
        executor = Executors.newFixedThreadPool(THREAD_POOL_SIZE, new ThreadFactory() {
            private final AtomicInteger threadNumber = new AtomicInteger(1);
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "AppWorker-" + threadNumber.getAndIncrement());
                t.setDaemon(true); // Ensure threads don't block JVM shutdown
                return t;
            }
        });
    }

    /**
     * Executes a task in the background thread pool.
     */
    public static void execute(Runnable task) {
        Runnable wrappedTask = wrapWithTenantContext(task);
        if (executor != null && !executor.isShutdown()) {
            executor.execute(wrappedTask);
        } else {
            logger.warn("Executor is shut down. Falling back to new thread (NOT RECOMMENDED).");
            Thread fallbackThread = new Thread(wrappedTask, "AppWorker-Fallback");
            fallbackThread.setDaemon(true);
            fallbackThread.start();
        }
    }

    /**
     * Executes a JavaFX Task in the background thread pool.
     */
    public static void runTask(javafx.concurrent.Task<?> task) {
        execute(task);
    }

    /**
     * Properly shuts down the executor service.
     */
    public static void shutdown() {
        if (executor != null) {
            logger.info("Shutting down AppExecutor...");
            executor.shutdownNow();
        }
    }

    private static Runnable wrapWithTenantContext(Runnable task) {
        int tenantId = TenantContext.getCurrentTenantId();
        return () -> {
            int previousTenantId = TenantContext.getCurrentTenantId();
            try {
                TenantContext.setCurrentTenantId(tenantId);
                task.run();
            } finally {
                TenantContext.setCurrentTenantId(previousTenantId);
            }
        };
    }
}
