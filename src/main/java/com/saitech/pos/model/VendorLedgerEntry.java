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
public class VendorLedgerEntry {
    private int id;
    @Builder.Default
    private int tenantId = 0;
    private int vendorId;
    @Builder.Default
    private LocalDate transactionDate = LocalDate.now();
    private String transactionType; // PURCHASE, PURCHASE_RETURN, PAYMENT, ADJUSTMENT, OPENING_BALANCE
    private Integer referenceId;
    private String referenceNo;
    @Builder.Default
    private BigDecimal debitAmount = BigDecimal.ZERO;  // Decreases payable
    @Builder.Default
    private BigDecimal creditAmount = BigDecimal.ZERO; // Increases payable
    @Builder.Default
    private BigDecimal runningBalance = BigDecimal.ZERO;
    private String notes;
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
    private Integer createdBy;
}
