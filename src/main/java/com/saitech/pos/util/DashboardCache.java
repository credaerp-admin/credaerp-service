package com.saitech.pos.util;

import com.saitech.pos.model.DashboardStats;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Thread-safe in-memory cache for Dashboard statistics to prevent redundant heavy DB queries.
 * Uses a TTL (Time-To-Live) of 60 seconds by default.
 */
public class DashboardCache {
    private static final long TTL_MS = TimeUnit.SECONDS.toMillis(120);
    private static final ConcurrentHashMap<Integer, CacheEntry> cache = new ConcurrentHashMap<>();

    public static DashboardStats get(int tenantId) {
        CacheEntry entry = cache.get(tenantId);
        if (entry != null && !entry.isExpired()) {
            return entry.stats;
        }
        return null;
    }

    public static void put(int tenantId, DashboardStats stats) {
        cache.put(tenantId, new CacheEntry(stats));
    }

    public static void invalidate(int tenantId) {
        cache.remove(tenantId);
    }

    public static void clear() {
        cache.clear();
    }

    private static class CacheEntry {
        final DashboardStats stats;
        final long createdAt;

        CacheEntry(DashboardStats stats) {
            this.stats = stats;
            this.createdAt = System.currentTimeMillis();
        }

        boolean isExpired() {
            return (System.currentTimeMillis() - createdAt) > TTL_MS;
        }
    }
}
