package com.saitech.pos.model;

import java.time.LocalDateTime;

/**
 * Stable cursor for keyset pagination of large report exports.
 */
public record ReportCursor(LocalDateTime lastSeenAt, long lastSeenId) {
    public static ReportCursor beginning() {
        return new ReportCursor(null, 0);
    }
}
