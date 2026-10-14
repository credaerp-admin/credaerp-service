package com.saitech.pos.model;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record OwnerReportDeliveryStatus(String status, LocalDate businessDate,
                                        LocalDateTime sentAt, int retryCount,
                                        String lastError) {
    public String displayText() {
        if (status == null) return "No owner report has been generated yet.";
        if ("SENT".equals(status)) return "Last report sent successfully for " + businessDate + (sentAt == null ? "" : " at " + sentAt);
        if (lastError != null && !lastError.isBlank()) return "Last status: " + status + " — " + lastError;
        return "Last status: " + status + " (attempts: " + retryCount + ")";
    }
}
