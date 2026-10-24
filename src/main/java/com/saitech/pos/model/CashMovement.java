package com.saitech.pos.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Domain model representing cash movement (withdrawals / drops / float additions)
 * from the cash drawer.
 */
public class CashMovement {
    public static final String TYPE_CASH_OUT = "CASH_OUT";
    public static final String TYPE_CASH_IN = "CASH_IN";

    public static final String CAT_BANK_DEPOSIT = "BANK_DEPOSIT";
    public static final String CAT_OWNER_DRAWING = "OWNER_DRAWING";
    public static final String CAT_PETTY_EXPENSE = "PETTY_EXPENSE";
    public static final String CAT_SAFE_DROP = "SAFE_DROP";
    public static final String CAT_OTHER = "OTHER";

    private long id;
    private int tenantId = 1;
    private String movementNo;
    private String movementType = TYPE_CASH_OUT;
    private String category = CAT_PETTY_EXPENSE;
    private BigDecimal amount = BigDecimal.ZERO;
    private String recipientName;
    private String reason;
    private Integer performedBy;
    private String performedByName;
    private LocalDate movementDate = LocalDate.now();
    private LocalDateTime createdAt = LocalDateTime.now();
    private String terminalId;
    private Integer dayClosureId;

    public CashMovement() {}

    public CashMovement(String movementType, String category, BigDecimal amount, String recipientName, String reason) {
        this.movementType = movementType;
        this.category = category;
        this.amount = amount != null ? amount : BigDecimal.ZERO;
        this.recipientName = recipientName;
        this.reason = reason;
        this.movementDate = LocalDate.now();
        this.createdAt = LocalDateTime.now();
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }

    public int getTenantId() { return tenantId; }
    public void setTenantId(int tenantId) { this.tenantId = tenantId; }

    public String getMovementNo() { return movementNo; }
    public void setMovementNo(String movementNo) { this.movementNo = movementNo; }

    public String getMovementType() { return movementType; }
    public void setMovementType(String movementType) { this.movementType = movementType; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount != null ? amount : BigDecimal.ZERO; }

    public String getRecipientName() { return recipientName; }
    public void setRecipientName(String recipientName) { this.recipientName = recipientName; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public Integer getPerformedBy() { return performedBy; }
    public void setPerformedBy(Integer performedBy) { this.performedBy = performedBy; }

    public String getPerformedByName() { return performedByName; }
    public void setPerformedByName(String performedByName) { this.performedByName = performedByName; }

    public LocalDate getMovementDate() { return movementDate; }
    public void setMovementDate(LocalDate movementDate) { this.movementDate = movementDate; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public String getTerminalId() { return terminalId; }
    public void setTerminalId(String terminalId) { this.terminalId = terminalId; }

    public Integer getDayClosureId() { return dayClosureId; }
    public void setDayClosureId(Integer dayClosureId) { this.dayClosureId = dayClosureId; }

    public boolean isCashOut() {
        return TYPE_CASH_OUT.equalsIgnoreCase(movementType);
    }

    public boolean isCashIn() {
        return TYPE_CASH_IN.equalsIgnoreCase(movementType);
    }

    public String getCategoryDisplayName() {
        if (category == null) return "General";
        return switch (category.toUpperCase()) {
            case CAT_BANK_DEPOSIT -> "Bank Deposit";
            case CAT_OWNER_DRAWING -> "Owner Drawing";
            case CAT_PETTY_EXPENSE -> "Petty / Shop Expense";
            case CAT_SAFE_DROP -> "Safe Drop";
            default -> "Other";
        };
    }
}
