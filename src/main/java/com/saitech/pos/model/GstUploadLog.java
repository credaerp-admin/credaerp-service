package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GstUploadLog {
    private int id;
    private int tenantId;
    private String gstin;
    private String period;
    private String type;
    private String status;
    private String referenceId;
    private String errorJson;
    private int retryCount;
    private LocalDateTime lastRetryAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
