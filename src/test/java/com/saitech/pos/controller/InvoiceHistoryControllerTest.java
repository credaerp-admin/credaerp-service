package com.saitech.pos.controller;

import com.saitech.pos.model.SaleInvoice;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InvoiceHistoryControllerTest {

    @Test
    void returnStatusOverridesPaidPaymentStatus() {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setPaymentStatus("Paid");
        invoice.setStatus("Returned");

        assertEquals("Returned", InvoiceHistoryController.displayInvoiceStatus(invoice));
    }

    @Test
    void partialReturnStatusOverridesPaidPaymentStatus() {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setPaymentStatus("Paid");
        invoice.setStatus("Partial Return");

        assertEquals("Partial Return", InvoiceHistoryController.displayInvoiceStatus(invoice));
    }

    @Test
    void paymentStatusIsUsedForNormalInvoice() {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setPaymentStatus("Partial");

        assertEquals("Partial", InvoiceHistoryController.displayInvoiceStatus(invoice));
    }
}
