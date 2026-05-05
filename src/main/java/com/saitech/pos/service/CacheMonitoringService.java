package com.saitech.pos.service;

import com.saitech.pos.util.QueryResultCache;
import com.saitech.pos.util.CacheStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Monitors cache performance and logs statistics.
 * The monitor thread is a daemon, but we keep an explicit reference so we
 * can interrupt it during shutdown before the JVM begins class-unloading.
 * Without this, the thread can wake from sleep after classes are unloaded and
 * throw NoClassDefFoundError inside the UncaughtExceptionHandler.
 */
public class CacheMonitoringService {
    private static final Logger logger = LoggerFactory.getLogger(CacheMonitoringService.class);
    private static final AtomicBoolean shuttingDown = new AtomicBoolean(false);
    private static volatile Thread monitorThread;

    /**
     * Log cache statistics every 5 minutes.
     */
    public static void schedulePeriodicReporting() {
        monitorThread = new Thread(() -> {
            while (!shuttingDown.get() && !Thread.currentThread().isInterrupted()) {
                try {
                    Thread.sleep(300_000); // 5 minutes
                    if (shuttingDown.get()) break;
                    QueryResultCache.getInstance().pruneExpiredEntries();
                    reportCacheStatistics();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            logger.debug("CacheMonitor thread exiting.");
        }, "CacheMonitor");
        monitorThread.setDaemon(true);
        monitorThread.start();
    }

    /**
     * Signal the monitor thread to stop and interrupt its sleep.
     * Must be called before closing the database pool and before System.exit().
     */
    public static void shutdown() {
        shuttingDown.set(true);
        Thread t = monitorThread;
        if (t != null) {
            t.interrupt();
        }
    }

    private static void reportCacheStatistics() {
        if (shuttingDown.get()) return;
        try {
            QueryResultCache cache = QueryResultCache.getInstance();
            CacheStats stats = cache.getStats();

            if (stats.totalAccesses() > 0) {
                logger.info(
                    "CACHE STATS | Entries: {} | Total Accesses: {} | Hits: {} | Hit Rate: {:.1f}%",
                    stats.entryCount(),
                    stats.totalAccesses(),
                    stats.totalHits(),
                    stats.hitRatePercent()
                );

                if (stats.hitRatePercent() < 50) {
                    logger.warn("Cache hit rate below 50% — may indicate cache invalidation issues");
                }
            }
        } catch (Exception e) {
            // Guard against any state issues during unplanned shutdown
            logger.debug("Cache stats reporting skipped: {}", e.getMessage());
        }
    }
}
