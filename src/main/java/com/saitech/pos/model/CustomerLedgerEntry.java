package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CustomerLedgerEntry {
    private int id;
    @Builder.Default
    private int tenantId = 0;
    private int customerId;
    @Builder.Default
    private LocalDate transactionDate = LocalDate.now();
    private String transactionType; // SALE, SALE_RETURN, PAYMENT, ADJUSTMENT, OPENING_BALANCE
    private Integer referenceId;
    private String referenceNo;
    @Builder.Default
    private BigDecimal debitAmount = BigDecimal.ZERO;  // Increases receivable (Sale)
    @Builder.Default
    private BigDecimal creditAmount = BigDecimal.ZERO; // Decreases receivable (Payment/Return)
    @Builder.Default
    private BigDecimal runningBalance = BigDecimal.ZERO;
    private String notes;
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
    private Integer createdBy;
}
