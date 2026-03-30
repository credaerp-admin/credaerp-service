package com.saitech.pos.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class DayClosure {
    private int id;
    private LocalDate closureDate;
    private int closedBy;
    private String closedByName;
    private LocalDateTime closedAt;
    
    private LocalDateTime openedAt = LocalDate.now().atStartOfDay();
    private String status = "OPEN"; // OPEN or CLOSED
    private BigDecimal openingBalance = BigDecimal.ZERO;
    private BigDecimal systemCash = BigDecimal.ZERO;
    private BigDecimal systemUpi = BigDecimal.ZERO;
    private BigDecimal systemCard = BigDecimal.ZERO;
    private BigDecimal systemTotalExpected = BigDecimal.ZERO;
    
    private BigDecimal actualCashCounted = BigDecimal.ZERO;
    private BigDecimal cashShortExcess = BigDecimal.ZERO;
    
    private String notes;

    // Getters and Setters
    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public LocalDate getClosureDate() { return closureDate; }
    public void setClosureDate(LocalDate closureDate) { this.closureDate = closureDate; }
    public int getClosedBy() { return closedBy; }
    public void setClosedBy(int closedBy) { this.closedBy = closedBy; }
    public String getClosedByName() { return closedByName; }
    public void setClosedByName(String closedByName) { this.closedByName = closedByName; }
    public LocalDateTime getClosedAt() { return closedAt; }
    public void setClosedAt(LocalDateTime closedAt) { this.closedAt = closedAt; }
    public BigDecimal getOpeningBalance() { return openingBalance; }
    public void setOpeningBalance(BigDecimal openingBalance) { this.openingBalance = openingBalance; }
    public BigDecimal getSystemCash() { return systemCash; }
    public void setSystemCash(BigDecimal systemCash) { this.systemCash = systemCash; }
    public BigDecimal getSystemUpi() { return systemUpi; }
    public void setSystemUpi(BigDecimal systemUpi) { this.systemUpi = systemUpi; }
    public BigDecimal getSystemCard() { return systemCard; }
    public void setSystemCard(BigDecimal systemCard) { this.systemCard = systemCard; }
    public BigDecimal getSystemTotalExpected() { return systemTotalExpected; }
    public void setSystemTotalExpected(BigDecimal systemTotalExpected) { this.systemTotalExpected = systemTotalExpected; }
    public BigDecimal getActualCashCounted() { return actualCashCounted; }
    public void setActualCashCounted(BigDecimal actualCashCounted) { this.actualCashCounted = actualCashCounted; }
    public BigDecimal getCashShortExcess() { return cashShortExcess; }
    public void setCashShortExcess(BigDecimal cashShortExcess) { this.cashShortExcess = cashShortExcess; }
    public LocalDateTime getOpenedAt() { return openedAt; }
    public void setOpenedAt(LocalDateTime openedAt) { this.openedAt = openedAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
}
