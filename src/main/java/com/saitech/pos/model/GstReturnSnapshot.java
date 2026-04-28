package com.saitech.pos.model;

import java.time.LocalDateTime;

/**
 * Immutable data record for GST Return Snapshot.
 * Optimized for Java 25 performance.
 */
public record GstReturnSnapshot(
    int id,
    int tenantId,
    String gstin,
    String period, // MMYYYY
    String type,   // GSTR1, GSTR3B
    String jsonData,
    String status, // DRAFT, FILED
    LocalDateTime createdAt
) {
}
