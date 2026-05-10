package com.saitech.pos.util;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A lightweight, in-memory cache manager for offline desktop usage.
 * Supports time-to-live (TTL) expiration for short-lived caches.
 */
public class CacheManager {

    private static final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    private static class CacheEntry {
        Object value;
        long expiryTime; // 0 means no expiration

        CacheEntry(Object value, long expiryTime) {
            this.value = value;
            this.expiryTime = expiryTime;
        }

        boolean isExpired() {
            return expiryTime > 0 && System.currentTimeMillis() > expiryTime;
        }
    }

    /**
     * Put an object into the cache with a specific time-to-live (TTL) in milliseconds.
     */
    public static void put(String key, Object value, long ttlMillis) {
        long expiry = ttlMillis > 0 ? System.currentTimeMillis() + ttlMillis : 0;
        cache.put(key, new CacheEntry(value, expiry));
    }

    /**
     * Put an object into the cache with no expiration.
     */
    public static void put(String key, Object value) {
        put(key, value, 0);
    }

    /**
     * Get an object from the cache. Returns null if not found or expired.
     */
    @SuppressWarnings("unchecked")
    public static <T> T get(String key) {
        CacheEntry entry = cache.get(key);
        if (entry != null) {
            if (entry.isExpired()) {
                cache.remove(key);
                return null;
            }
            return (T) entry.value;
        }
        return null;
    }

    /**
     * Remove an object from the cache.
     */
    public static void remove(String key) {
        cache.remove(key);
    }

    /**
     * Clear all objects from the cache.
     */
    public static void clear() {
        cache.clear();
    }

    /**
     * Remove all objects whose keys start with the given prefix.
     */
    public static void removeByPrefix(String prefix) {
        if (prefix == null || prefix.isEmpty()) return;
        cache.keySet().removeIf(key -> key.startsWith(prefix));
    }
}
