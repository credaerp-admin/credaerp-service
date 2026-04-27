package com.saitech.pos.util;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Centralized executor service for running background tasks.
 * Prevents thread exhaustion and simplifies thread management.
 */
public class AppExecutor {
    private static final Logger logger = LoggerFactory.getLogger(AppExecutor.class);
    private static final ReentrantLock EXECUTOR_LOCK = new ReentrantLock();
    private static volatile java.util.concurrent.ExecutorService executor;
    private static volatile java.util.concurrent.ScheduledExecutorService scheduler;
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

    public static void runTask(javafx.concurrent.Task<?> task) {
        execute(task);
    }

    /**
     * Schedules a task to run at fixed rate.
     */
    public static void scheduleAtFixedRate(Runnable task, long initialDelay, long period, java.util.concurrent.TimeUnit unit) {
        Runnable wrappedTask = wrapWithTenantContext(task);
        getScheduler().scheduleAtFixedRate(wrappedTask, initialDelay, period, unit);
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
        
        java.util.concurrent.ScheduledExecutorService currentScheduler = scheduler;
        scheduler = null;
        if (currentScheduler != null) {
            logger.info("Shutting down AppScheduler...");
            currentScheduler.shutdownNow();
        }
    }

    private static ExecutorService getExecutor() {
        ExecutorService currentExecutor = executor;
        if (currentExecutor == null || currentExecutor.isShutdown() || currentExecutor.isTerminated()) {
            EXECUTOR_LOCK.lock();
            try {
                currentExecutor = executor;
                if (currentExecutor == null || currentExecutor.isShutdown() || currentExecutor.isTerminated()) {
                    logger.info("Initializing AppExecutor with Java 25 virtual threads");
                    executor = currentExecutor = Executors.newVirtualThreadPerTaskExecutor();
                }
            } finally {
                EXECUTOR_LOCK.unlock();
            }
        }
        return currentExecutor;
    }

    private static java.util.concurrent.ScheduledExecutorService getScheduler() {
        java.util.concurrent.ScheduledExecutorService currentScheduler = scheduler;
        if (currentScheduler == null || currentScheduler.isShutdown() || currentScheduler.isTerminated()) {
            EXECUTOR_LOCK.lock();
            try {
                currentScheduler = scheduler;
                if (currentScheduler == null || currentScheduler.isShutdown() || currentScheduler.isTerminated()) {
                    scheduler = currentScheduler = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                        Thread t = new Thread(r, "AppScheduler");
                        t.setDaemon(true);
                        return t;
                    });
                }
            } finally {
                EXECUTOR_LOCK.unlock();
            }
        }
        return currentScheduler;
    }

    private static Runnable wrapWithTenantContext(Runnable task) {
        int tenantId = TenantContext.getCurrentTenantId();
        return () -> TenantContext.runWithTenant(tenantId, task);
    }
}
