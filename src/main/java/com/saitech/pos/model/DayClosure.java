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
    private Integer terminalId;
    private String denominationJson;
    
    private LocalDateTime openedAt = LocalDate.now().atStartOfDay();
    private String status = "OPEN"; // OPEN or CLOSED
    private BigDecimal openingBalance = BigDecimal.ZERO;
    private BigDecimal systemCash = BigDecimal.ZERO;
    private BigDecimal systemUpi = BigDecimal.ZERO;
    private BigDecimal systemCard = BigDecimal.ZERO;
    private BigDecimal systemBankTransfer = BigDecimal.ZERO;
    private BigDecimal systemCredit = BigDecimal.ZERO;
    private BigDecimal systemOther = BigDecimal.ZERO;
    private BigDecimal systemTotalExpected = BigDecimal.ZERO;
    
    private BigDecimal actualCashCounted = BigDecimal.ZERO;
    private BigDecimal cashShortExcess = BigDecimal.ZERO;
    private BigDecimal cashWithdrawn = BigDecimal.ZERO;
    private BigDecimal cashIn = BigDecimal.ZERO;
    
    private String notes;

    // Financial Summary Fields (Phase 2)
    private int salesCount = 0;
    private BigDecimal salesValue = BigDecimal.ZERO;
    private int returnsCount = 0;
    private BigDecimal returnsValue = BigDecimal.ZERO;
    private BigDecimal totalCgst = BigDecimal.ZERO;
    private BigDecimal totalSgst = BigDecimal.ZERO;
    private BigDecimal totalIgst = BigDecimal.ZERO;
    private BigDecimal outstandingReceivables = BigDecimal.ZERO;
    private BigDecimal outstandingPayables = BigDecimal.ZERO;
    private BigDecimal grossProfit = BigDecimal.ZERO;
    private int unresolvedGlFailures = 0;
    private BigDecimal creditCollectedCash = BigDecimal.ZERO;
    private BigDecimal creditCollectedTotal = BigDecimal.ZERO;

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
    public BigDecimal getSystemBankTransfer() { return systemBankTransfer; }
    public void setSystemBankTransfer(BigDecimal systemBankTransfer) { this.systemBankTransfer = systemBankTransfer; }
    public BigDecimal getSystemCredit() { return systemCredit; }
    public void setSystemCredit(BigDecimal systemCredit) { this.systemCredit = systemCredit; }
    public BigDecimal getSystemOther() { return systemOther; }
    public void setSystemOther(BigDecimal systemOther) { this.systemOther = systemOther; }
    public BigDecimal getSystemTotalExpected() { return systemTotalExpected; }
    public void setSystemTotalExpected(BigDecimal systemTotalExpected) { this.systemTotalExpected = systemTotalExpected; }
    public BigDecimal getActualCashCounted() { return actualCashCounted; }
    public void setActualCashCounted(BigDecimal actualCashCounted) { this.actualCashCounted = actualCashCounted; }
    public BigDecimal getCashShortExcess() { return cashShortExcess; }
    public void setCashShortExcess(BigDecimal cashShortExcess) { this.cashShortExcess = cashShortExcess; }
    public BigDecimal getCashWithdrawn() { return cashWithdrawn != null ? cashWithdrawn : BigDecimal.ZERO; }
    public void setCashWithdrawn(BigDecimal cashWithdrawn) { this.cashWithdrawn = cashWithdrawn != null ? cashWithdrawn : BigDecimal.ZERO; }
    public BigDecimal getCashIn() { return cashIn != null ? cashIn : BigDecimal.ZERO; }
    public void setCashIn(BigDecimal cashIn) { this.cashIn = cashIn != null ? cashIn : BigDecimal.ZERO; }
    public LocalDateTime getOpenedAt() { return openedAt; }
    public void setOpenedAt(LocalDateTime openedAt) { this.openedAt = openedAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) {
        this.status = status == null ? null : status.trim().toUpperCase(java.util.Locale.ROOT);
    }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    public int getSalesCount() { return salesCount; }
    public void setSalesCount(int salesCount) { this.salesCount = salesCount; }
    public BigDecimal getSalesValue() { return salesValue; }
    public void setSalesValue(BigDecimal salesValue) { this.salesValue = salesValue; }
    public int getReturnsCount() { return returnsCount; }
    public void setReturnsCount(int returnsCount) { this.returnsCount = returnsCount; }
    public BigDecimal getReturnsValue() { return returnsValue; }
    public void setReturnsValue(BigDecimal returnsValue) { this.returnsValue = returnsValue; }
    public BigDecimal getTotalCgst() { return totalCgst; }
    public void setTotalCgst(BigDecimal totalCgst) { this.totalCgst = totalCgst; }
    public BigDecimal getTotalSgst() { return totalSgst; }
    public void setTotalSgst(BigDecimal totalSgst) { this.totalSgst = totalSgst; }
    public BigDecimal getTotalIgst() { return totalIgst; }
    public void setTotalIgst(BigDecimal totalIgst) { this.totalIgst = totalIgst; }
    public BigDecimal getOutstandingReceivables() { return outstandingReceivables; }
    public void setOutstandingReceivables(BigDecimal outstandingReceivables) { this.outstandingReceivables = outstandingReceivables; }
    public BigDecimal getOutstandingPayables() { return outstandingPayables; }
    public void setOutstandingPayables(BigDecimal outstandingPayables) { this.outstandingPayables = outstandingPayables; }
    public BigDecimal getGrossProfit() { return grossProfit; }
    public void setGrossProfit(BigDecimal grossProfit) { this.grossProfit = grossProfit; }
    public int getUnresolvedGlFailures() { return unresolvedGlFailures; }
    public void setUnresolvedGlFailures(int unresolvedGlFailures) { this.unresolvedGlFailures = unresolvedGlFailures; }

    public Integer getTerminalId() { return terminalId; }
    public void setTerminalId(Integer terminalId) { this.terminalId = terminalId; }
    public String getDenominationJson() { return denominationJson; }
    public void setDenominationJson(String denominationJson) { this.denominationJson = denominationJson; }
    public BigDecimal getCreditCollectedCash() { return creditCollectedCash != null ? creditCollectedCash : BigDecimal.ZERO; }
    public void setCreditCollectedCash(BigDecimal creditCollectedCash) { this.creditCollectedCash = creditCollectedCash != null ? creditCollectedCash : BigDecimal.ZERO; }
    public BigDecimal getCreditCollectedTotal() { return creditCollectedTotal != null ? creditCollectedTotal : BigDecimal.ZERO; }
    public void setCreditCollectedTotal(BigDecimal creditCollectedTotal) { this.creditCollectedTotal = creditCollectedTotal != null ? creditCollectedTotal : BigDecimal.ZERO; }
}
