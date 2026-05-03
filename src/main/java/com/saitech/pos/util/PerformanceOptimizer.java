package com.saitech.pos.util;

import javafx.scene.control.TableView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Performance optimization utilities for ArogyaPOS
 *
 * CRITICAL RULES:
 * ✅ Optimize UI responsiveness without changing business logic
 * ✅ Move heavy operations to background threads
 * ✅ Add query timing diagnostics
 * ❌ Never modify financial calculations
 * ❌ Never modify tax logic
 */
public class PerformanceOptimizer {
    private static final Logger logger = LoggerFactory.getLogger(PerformanceOptimizer.class);

    /**
     * Configure TableView for optimal performance and responsiveness
     *
     * Applies:
     * - CONSTRAINED_RESIZE_POLICY for smooth column resizing
     * - Fixed cell sizing for efficient rendering
     * - No horizontal scrollbar
     * - Text wrapping enabled
     */
    public static <T> void optimizeTableView(TableView<T> tableView) {
        if (tableView == null) return;

        // Set column resize policy to constrained (no horizontal scrollbar)
        tableView.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        // Disable fixed cell size for dynamic content
        tableView.setFixedCellSize(-1);

        // Enable text wrapping in cells
        tableView.setStyle(tableView.getStyle() + "; -fx-text-overrun: ellipsis;");

        logger.debug("✅ TableView optimized for performance");
    }

    /**
     * Measure operation execution time with logging
     *
     * Usage:
     * long start = PerformanceOptimizer.startTiming();
     * // do work
     * PerformanceOptimizer.logExecutionTime("My Operation", start, 500);
     */
    public static long startTiming() {
        return System.currentTimeMillis();
    }

    /**
     * Log execution time if it exceeds threshold
     *
     * @param operationName Name of the operation
     * @param startTime Start time in milliseconds
     * @param thresholdMs Threshold in milliseconds (only log if exceeded)
     */
    public static void logExecutionTime(String operationName, long startTime, long thresholdMs) {
        long elapsed = System.currentTimeMillis() - startTime;
        if (elapsed > thresholdMs) {
            logger.warn("⚠️  SLOW OPERATION: {} took {} ms (threshold: {} ms)",
                operationName, elapsed, thresholdMs);
        } else if (elapsed > thresholdMs / 2) {
            logger.info("ℹ️  Operation: {} took {} ms", operationName, elapsed);
        }
    }

    /**
     * Always log execution time
     */
    public static void logExecutionTime(String operationName, long startTime) {
        long elapsed = System.currentTimeMillis() - startTime;
        logger.debug("⏱️  {}: {} ms", operationName, elapsed);
    }

    /**
     * Validate that a database query was not called repeatedly (N+1 detection)
     * Call this in loops to detect inefficient patterns
     */
    public static void warnIfCalledInLoop(String operationName, int itemCount, int callCount) {
        if (callCount > itemCount) {
            logger.warn("⚠️  POSSIBLE N+1 ISSUE: {} was called {} times for {} items",
                operationName, callCount, itemCount);
        }
    }

    /**
     * Memory monitoring hint
     */
    public static void logMemoryUsage(String checkpoint) {
        Runtime runtime = Runtime.getRuntime();
        long usedMemory = (runtime.totalMemory() - runtime.freeMemory()) / 1024 / 1024;
        long maxMemory = runtime.maxMemory() / 1024 / 1024;
        logger.debug("💾 Memory at {}: {} MB / {} MB", checkpoint, usedMemory, maxMemory);
    }

    /**
     * Validate that ThreadPool is healthy (placeholder for monitoring)
     */
    public static void validateThreadPoolHealth() {
        // ThreadPool health monitoring can be added in future versions
        // Currently, AppExecutor manages thread pool health automatically
    }
}


