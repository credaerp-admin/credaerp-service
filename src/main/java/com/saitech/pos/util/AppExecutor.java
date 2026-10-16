package com.saitech.pos.util;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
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

    /**
     * C2 Fix: Bounded semaphore to prevent query storms.
     * Limits concurrent DB-heavy background tasks to 6 — well within the
     * desktop HikariCP baseline of 20 connections.
     * The remaining pool slots are reserved for foreground UI-driven transactions (POS, reports).
     */
    private static final Semaphore DB_CONCURRENCY_LIMITER = new Semaphore(6, true);

    public static void setTestExecutor(java.util.concurrent.Executor executor) {
        testExecutor = executor;
    }

    /**
     * Executes a general background task (no DB concurrency limit).
     * For tasks that do NOT need a DB connection (UI updates, file I/O, etc.).
     */
    public static void execute(Runnable task) {
        if (testExecutor != null) {
            testExecutor.execute(task);
            return;
        }
        Runnable wrappedTask = wrapWithTenantContext(task);
        getExecutorService().execute(wrappedTask);
    }

    /**
     * C2 Fix: Executes a DB-heavy background task with concurrency limiting.
     * Acquires a slot from the semaphore before running, ensuring at most 6
     * concurrent DB-heavy tasks — preventing HikariCP pool exhaustion.
     *
     * Use this for: dashboard loading, report generation, GST filing, IRN processing.
     * Use execute() for: UI state updates, file I/O, non-DB background work.
     */
    public static void executeDbTask(Runnable task) {
        if (testExecutor != null) {
            testExecutor.execute(task);
            return;
        }
        Runnable wrappedTask = wrapWithTenantContext(task);
        getExecutorService().execute(() -> {
            DB_CONCURRENCY_LIMITER.acquireUninterruptibly();
            try {
                wrappedTask.run();
            } finally {
                DB_CONCURRENCY_LIMITER.release();
            }
        });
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
            currentExecutor.shutdown();
            try {
                if (!currentExecutor.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS)) {
                    currentExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                currentExecutor.shutdownNow();
            }
        }
        
        java.util.concurrent.ScheduledExecutorService currentScheduler = scheduler;
        scheduler = null;
        if (currentScheduler != null) {
            logger.info("Shutting down AppScheduler...");
            currentScheduler.shutdownNow();
        }
    }

    public static ExecutorService getExecutorService() {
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
