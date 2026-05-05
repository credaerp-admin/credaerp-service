package com.saitech.pos.event;

import java.math.BigDecimal;

/**
 * Event fired when a sale is successfully completed and committed to the database.
 */
public class SaleCompletedEvent {
    private final int invoiceId;
    private final BigDecimal netAmount;

    public SaleCompletedEvent(int invoiceId, BigDecimal netAmount) {
        this.invoiceId = invoiceId;
        this.netAmount = netAmount;
    }

    public int getInvoiceId() {
        return invoiceId;
    }

    public BigDecimal getNetAmount() {
        return netAmount;
    }
}
