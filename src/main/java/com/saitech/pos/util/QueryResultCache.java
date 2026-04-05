package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Query Result Cache - Caches frequently accessed dashboard queries
 * to reduce database load and improve response times
 */
public class QueryResultCache {
    private static final Logger logger = LoggerFactory.getLogger(QueryResultCache.class);
    
    private static final QueryResultCache INSTANCE = new QueryResultCache();
    
    // Cache configuration
    private static final int CACHE_TTL_SECONDS = 60; // 1 minute default TTL
    private static final int CLEANUP_INTERVAL_SECONDS = 30; // Cleanup every 30 seconds
    
    private final ConcurrentHashMap<String, CacheEntry<?>> cache = new ConcurrentHashMap<>();
    private final ScheduledExecutorService cleanupExecutor = new ScheduledThreadPoolExecutor(1, r -> {
        Thread t = new Thread(r, "QueryCacheCleanup");
        t.setDaemon(true);
        return t;
    });
    
    private QueryResultCache() {
        startCleanupTask();
    }
    
    public static QueryResultCache getInstance() {
        return INSTANCE;
    }
    
    /**
     * Get from cache with automatic expiration
     */
    @SuppressWarnings("unchecked")
    public <T> T get(String key) {
        CacheEntry<?> entry = cache.get(key);
        
        if (entry == null) {
            return null;
        }
        
        if (entry.isExpired()) {
            cache.remove(key);
            return null;
        }
        
        entry.incrementAccessCount();
        return (T) entry.value;
    }
    
    /**
     * Put in cache with default TTL
     */
    public <T> void put(String key, T value) {
        put(key, value, CACHE_TTL_SECONDS);
    }
    
    /**
     * Put in cache with custom TTL
     */
    public <T> void put(String key, T value, int ttlSeconds) {
        cache.put(key, new CacheEntry<>(value, ttlSeconds));
        logger.debug("Cache HIT (key: {}): Cached for {} seconds", key, ttlSeconds);
    }
    
    /**
     * Clear specific cache entry
     */
    public void invalidate(String key) {
        cache.remove(key);
        logger.debug("Cache invalidated: {}", key);
    }
    
    /**
     * Clear all cache entries for a tenant
     */
    public void invalidateTenant(int tenantId) {
        cache.entrySet().removeIf(entry -> entry.getKey().startsWith("tenant_" + tenantId));
        logger.info("Cache cleared for tenant: {}", tenantId);
    }
    
    /**
     * Clear all cache
     */
    public void clearAll() {
        cache.clear();
        logger.info("All cache cleared");
    }
    
    /**
     * Get cache statistics
     */
    public CacheStats getStats() {
        long totalAccesses = 0;
        long totalHits = 0;
        int entryCount = 0;
        
        for (CacheEntry<?> entry : cache.values()) {
            totalAccesses += entry.accessCount;
            totalHits += entry.accessCount > 0 ? 1 : 0;
            entryCount++;
        }
        
        double hitRate = totalAccesses > 0 ? (totalHits * 100.0) / totalAccesses : 0;
        
        return new CacheStats(entryCount, totalAccesses, totalHits, hitRate);
    }
    
    /**
     * Start periodic cleanup of expired entries
     */
    private void startCleanupTask() {
        cleanupExecutor.scheduleAtFixedRate(
            this::performCleanup,
            CLEANUP_INTERVAL_SECONDS,
            CLEANUP_INTERVAL_SECONDS,
            TimeUnit.SECONDS
        );
    }
    
    /**
     * Remove all expired entries
     */
    private void performCleanup() {
        int beforeSize = cache.size();
        cache.entrySet().removeIf(entry -> entry.getValue().isExpired());
        int afterSize = cache.size();
        
        if (beforeSize != afterSize) {
            logger.debug("Cache cleanup: {} entries removed", beforeSize - afterSize);
        }
    }
    
    // ============ Inner Classes ============
    
    private static class CacheEntry<T> {
        T value;
        long createdTime;
        long ttlSeconds;
        long accessCount;
        
        CacheEntry(T value, long ttlSeconds) {
            this.value = value;
            this.ttlSeconds = ttlSeconds;
            this.createdTime = System.currentTimeMillis();
            this.accessCount = 0;
        }
        
        boolean isExpired() {
            long elapsedSeconds = (System.currentTimeMillis() - createdTime) / 1000;
            return elapsedSeconds > ttlSeconds;
        }
        
        void incrementAccessCount() {
            accessCount++;
        }
    }
    
    public static class CacheStats {
        public int entryCount;
        public long totalAccesses;
        public long totalHits;
        public double hitRatePercent;
        
        public CacheStats(int entryCount, long totalAccesses, long totalHits, double hitRatePercent) {
            this.entryCount = entryCount;
            this.totalAccesses = totalAccesses;
            this.totalHits = totalHits;
            this.hitRatePercent = hitRatePercent;
        }
        
        @Override
        public String toString() {
            return String.format("Cache Stats: %d entries, %d accesses, %.1f%% hit rate",
                entryCount, totalAccesses, hitRatePercent);
        }
    }
}

