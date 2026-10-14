package com.saitech.pos.model;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record OwnerReportJob(long id, int tenantId, LocalDate businessDate,
                             LocalDateTime periodStart, LocalDateTime periodEnd,
                             Integer closureId, String reportVersion,
                             String triggerSource, String status, String recipient,
                             boolean provisional, int retryCount,
                             LocalDateTime nextRetryAt, String lastError) {
    public boolean isDue(LocalDateTime now) {
        return ("PENDING".equals(status) || "READY".equals(status)
                || "RETRY_WAIT".equals(status))
                && (nextRetryAt == null || !nextRetryAt.isAfter(now));
    }
}
