package com.saitech.pos.event;

import java.math.BigDecimal;

import com.saitech.pos.model.SaleInvoice;

/**
 * Event fired when a sale is successfully completed and committed to the database.
 */
public class SaleCompletedEvent {
    private final int invoiceId;
    private final BigDecimal netAmount;
    private final SaleInvoice saleInvoice;

    public SaleCompletedEvent(int invoiceId, BigDecimal netAmount, SaleInvoice saleInvoice) {
        this.invoiceId = invoiceId;
        this.netAmount = netAmount;
        this.saleInvoice = saleInvoice;
    }

    public int getInvoiceId() {
        return invoiceId;
    }

    public BigDecimal getNetAmount() {
        return netAmount;
    }

    public SaleInvoice getSaleInvoice() {
        return saleInvoice;
    }
}
