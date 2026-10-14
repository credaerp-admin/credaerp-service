package com.saitech.pos.util;

import com.saitech.pos.model.DashboardStats;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Thread-safe in-memory cache for Dashboard statistics to prevent redundant heavy DB queries.
 * Uses a fresh TTL plus a bounded stale window. Writes and MV refreshes mark
 * entries stale instead of deleting the last usable dashboard snapshot.
 */
public class DashboardCache {
    private static final long TTL_MS = TimeUnit.SECONDS.toMillis(120);
    private static final long STALE_TTL_MS = TimeUnit.MINUTES.toMillis(15);
    private static final ConcurrentHashMap<Integer, CacheEntry> cache = new ConcurrentHashMap<>();

    public static DashboardStats get(int tenantId) {
        CacheEntry entry = cache.get(tenantId);
        if (entry != null && entry.isFresh()) {
            return entry.stats;
        }
        return null;
    }

    /** Returns the last snapshot during a bounded stale-while-revalidate window. */
    public static DashboardStats getStale(int tenantId) {
        CacheEntry entry = cache.get(tenantId);
        return entry != null && entry.isUsableAsStale() ? entry.stats : null;
    }

    public static void put(int tenantId, DashboardStats stats) {
        cache.put(tenantId, new CacheEntry(stats));
    }

    /** Seeds an empty fallback only when no usable snapshot exists. */
    public static void putIfAbsent(int tenantId, DashboardStats stats) {
        cache.putIfAbsent(tenantId, new CacheEntry(stats));
    }

    public static void invalidate(int tenantId) {
        CacheEntry entry = cache.get(tenantId);
        if (entry != null) {
            entry.markStale();
        }
    }

    /** Marks all snapshots stale while preserving them for responsive reads. */
    public static void markAllStale() {
        cache.values().forEach(CacheEntry::markStale);
    }

    public static void clear() {
        cache.clear();
    }

    private static class CacheEntry {
        final DashboardStats stats;
        final long createdAt;
        volatile boolean stale;

        CacheEntry(DashboardStats stats) {
            this.stats = stats;
            this.createdAt = System.currentTimeMillis();
        }

        boolean isFresh() {
            return !stale && (System.currentTimeMillis() - createdAt) <= TTL_MS;
        }

        boolean isUsableAsStale() {
            return (System.currentTimeMillis() - createdAt) <= STALE_TTL_MS;
        }

        void markStale() {
            stale = true;
        }
    }
}
