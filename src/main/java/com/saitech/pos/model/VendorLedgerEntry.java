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
    private int tenantId;
    private int vendorId;
    private LocalDate transactionDate;
    private String transactionType; // PURCHASE, PURCHASE_RETURN, PAYMENT, ADJUSTMENT, OPENING_BALANCE
    private Integer referenceId;
    private String referenceNo;
    private BigDecimal debitAmount;  // Decreases payable
    private BigDecimal creditAmount; // Increases payable
    private BigDecimal runningBalance;
    private String notes;
    private LocalDateTime createdAt;
    private Integer createdBy;
}
