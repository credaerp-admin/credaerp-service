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
    // Several screens fan out row/count/totals work in parallel. Keep a sane floor so
    // low-core production machines do not serialize those background operations.
    private static final int THREAD_POOL_SIZE = Math.max(4, Runtime.getRuntime().availableProcessors() * 2);
    private static final Object EXECUTOR_LOCK = new Object();
    private static volatile ExecutorService executor;
    private static java.util.concurrent.Executor testExecutor;

    public static void setTestExecutor(java.util.concurrent.Executor executor) {
        testExecutor = executor;
    }

    /**
     * Executes a task in the background thread pool.
     */
    public static void execute(Runnable task) {
        if (testExecutor != null) {
            testExecutor.execute(task);
            return;
        }
        Runnable wrappedTask = wrapWithTenantContext(task);
        getExecutor().execute(wrappedTask);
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
        ExecutorService currentExecutor = executor;
        executor = null;
        if (currentExecutor != null) {
            logger.info("Shutting down AppExecutor...");
            currentExecutor.shutdownNow();
        }
    }

    private static ExecutorService getExecutor() {
        ExecutorService currentExecutor = executor;
        if (currentExecutor == null || currentExecutor.isShutdown() || currentExecutor.isTerminated()) {
            synchronized (EXECUTOR_LOCK) {
                currentExecutor = executor;
                if (currentExecutor == null || currentExecutor.isShutdown() || currentExecutor.isTerminated()) {
                    logger.info("Initializing AppExecutor with pool size: {}", THREAD_POOL_SIZE);
                    executor = currentExecutor = Executors.newFixedThreadPool(THREAD_POOL_SIZE, new ThreadFactory() {
                        private final AtomicInteger threadNumber = new AtomicInteger(1);

                        @Override
                        public Thread newThread(Runnable r) {
                            Thread t = new Thread(r, "AppWorker-" + threadNumber.getAndIncrement());
                            t.setDaemon(true);
                            return t;
                        }
                    });
                }
            }
        }
        return currentExecutor;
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
