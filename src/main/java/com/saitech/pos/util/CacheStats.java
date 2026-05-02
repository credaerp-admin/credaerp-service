package com.saitech.pos.util;

/**
 * Snapshot of cache performance statistics.
 * Refactored to a top-level record to resolve ClassNotFoundException in background threads.
 * 
 * @param entryCount Current number of items in cache
 * @param totalAccesses Total number of cache requests
 * @param totalHits Total number of cache hits
 * @param hitRatePercent Percentage of requests that were hits (0.0 to 100.0)
 */
public record CacheStats(
    int entryCount,
    long totalAccesses,
    long totalHits,
    double hitRatePercent
) {
    @Override
    public String toString() {
        return String.format("Cache Stats: %d entries, %d accesses, %.1f%% hit rate",
            entryCount, totalAccesses, hitRatePercent);
    }
}
