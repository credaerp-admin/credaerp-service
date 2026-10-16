package com.saitech.pos.model;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class AdvanceOrderRefund {
    private int id;
    private int advanceOrderId;
    private int customerId;
    private String refundNo;
    private LocalDateTime refundDate;
    private BigDecimal amount = BigDecimal.ZERO;
    private String refundMode;
    private String externalReferenceNo;
    private String reason;
    private int createdBy;
    private int tenantId;
    private LocalDateTime createdAt;
}
