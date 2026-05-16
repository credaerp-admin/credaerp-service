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
    private int tenantId;
    private int customerId;
    private LocalDate transactionDate;
    private String transactionType; // SALE, SALE_RETURN, PAYMENT, ADJUSTMENT, OPENING_BALANCE
    private Integer referenceId;
    private String referenceNo;
    private BigDecimal debitAmount;  // Increases receivable (Sale)
    private BigDecimal creditAmount; // Decreases receivable (Payment/Return)
    private BigDecimal runningBalance;
    private String notes;
    private LocalDateTime createdAt;
    private Integer createdBy;
}
