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
public class EInvoiceAuditLog {
    private Long id;
    private int tenantId;
    private int invoiceId;
    private String requestJson;
    private String responseJson;
    private String status;
    private String errorMessage;
    private LocalDateTime createdAt;
}
