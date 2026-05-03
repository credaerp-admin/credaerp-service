package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Query Result Cache - Caches frequently accessed dashboard queries
 * to reduce database load and improve response times.
 * M2 Audit Fix: Implements LRU eviction to prevent memory bloat while keeping relevant data.
 */
public class QueryResultCache {
    private static final Logger logger = LoggerFactory.getLogger(QueryResultCache.class);
    
    private static final QueryResultCache INSTANCE = new QueryResultCache();
    
    // Cache configuration
    private static final int CACHE_TTL_SECONDS = 60; // 1 minute default TTL
    private static final int CLEANUP_INTERVAL_SECONDS = 30; // Cleanup every 30 seconds
    private static final int MAX_ENTRIES = 5000;
    
    // M2 Audit Fix: Use LinkedHashMap with accessOrder=true for LRU behavior
    private final Map<String, CacheEntry<?>> cache = Collections.synchronizedMap(
        new LinkedHashMap<String, CacheEntry<?>>(128, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CacheEntry<?>> eldest) {
                return size() > MAX_ENTRIES;
            }
        }
    );

    private final AtomicLong totalGets = new AtomicLong();
    private final AtomicLong totalHits = new AtomicLong();
    private final ScheduledExecutorService cleanupExecutor = new ScheduledThreadPoolExecutor(1, r -> {
        Thread t = new Thread(r, "QueryCacheCleanup");
        t.setDaemon(true);
        return t;
    });

    private volatile boolean shutdown;
    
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
        totalGets.incrementAndGet();
        CacheEntry<?> entry = cache.get(key);
        
        if (entry == null) {
            return null;
        }
        
        if (entry.isExpired()) {
            cache.remove(key);
            return null;
        }
        
        totalHits.incrementAndGet();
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
        logger.debug("Cache PUT (key: {}): Cached for {} seconds", key, ttlSeconds);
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
        String prefix = "tenant_" + tenantId;
        synchronized (cache) {
            cache.entrySet().removeIf(entry -> entry.getKey().startsWith(prefix));
        }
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
     * Stop the background cleanup thread (call on app shutdown).
     */
    public void shutdown() {
        shutdown = true;
        cleanupExecutor.shutdownNow();
        cache.clear();
        logger.info("Query result cache shut down");
    }
    
    /**
     * Get cache statistics
     */
    public CacheStats getStats() {
        long gets = totalGets.get();
        long hits = totalHits.get();
        int entryCount = cache.size();
        double hitRate = gets > 0 ? (hits * 100.0) / gets : 0;
        return new CacheStats(entryCount, gets, hits, hitRate);
    }
    
    /**
     * Start periodic cleanup of expired entries
     */
    private void startCleanupTask() {
        cleanupExecutor.scheduleAtFixedRate(
            this::pruneExpiredEntries,
            CLEANUP_INTERVAL_SECONDS,
            CLEANUP_INTERVAL_SECONDS,
            TimeUnit.SECONDS
        );
    }
    
    /**
     * Remove all expired entries
     */
    public void pruneExpiredEntries() {
        if (shutdown) {
            return;
        }
        synchronized (cache) {
            int beforeSize = cache.size();
            cache.entrySet().removeIf(entry -> entry.getValue().isExpired());
            int afterSize = cache.size();
            if (beforeSize != afterSize) {
                logger.debug("Cache cleanup: {} entries removed", beforeSize - afterSize);
            }
        }
    }
    
    // ============ Inner Classes ============
    
    private static class CacheEntry<T> {
        T value;
        long createdTime;
        long ttlSeconds;
        
        CacheEntry(T value, long ttlSeconds) {
            this.value = value;
            this.ttlSeconds = ttlSeconds;
            this.createdTime = System.currentTimeMillis();
        }
        
        boolean isExpired() {
            long elapsedSeconds = (System.currentTimeMillis() - createdTime) / 1000;
            return elapsedSeconds > ttlSeconds;
        }
    }
}

