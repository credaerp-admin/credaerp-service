package com.saitech.pos.util;

/** Immutable snapshot of query-cache activity for diagnostics. */
public record CacheStats(int entryCount, long totalAccesses, long totalHits, double hitRatePercent) {
}
