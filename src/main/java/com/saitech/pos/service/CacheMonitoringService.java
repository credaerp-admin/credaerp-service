package com.saitech.pos.service;

import com.saitech.pos.util.QueryResultCache;
import com.saitech.pos.util.CacheStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Monitors cache performance and logs statistics
 */
public class CacheMonitoringService {
    private static final Logger logger = LoggerFactory.getLogger(CacheMonitoringService.class);
    
    /**
     * Log cache statistics every 5 minutes
     */
    public static void schedulePeriodicReporting() {
        Thread monitorThread = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(300000); // 5 minutes
                    QueryResultCache.getInstance().pruneExpiredEntries();
                    reportCacheStatistics();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }, "CacheMonitor");
        monitorThread.setDaemon(true);
        monitorThread.start();
    }
    
    private static void reportCacheStatistics() {
        QueryResultCache cache = QueryResultCache.getInstance();
        CacheStats stats = cache.getStats();
        
        if (stats.totalAccesses() > 0) {
            logger.info(
                "📊 CACHE STATS | Entries: {} | Total Accesses: {} | Hits: {} | Hit Rate: {:.1f}%",
                stats.entryCount(),
                stats.totalAccesses(),
                stats.totalHits(),
                stats.hitRatePercent()
            );
            
            // Alert if hit rate too low
            if (stats.hitRatePercent() < 50) {
                logger.warn("⚠️  Cache hit rate below 50% - may indicate cache invalidation issues");
            }
        }
    }
}
