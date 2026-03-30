package com.saitech.pos.controller;

import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleReturnItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SalesReturnControllerTest {

    @Test
    void buildReturnItemUsesOriginalSaleLineAmounts() {
        SaleItem original = new SaleItem();
        original.setId(11);
        original.setItemId(101);
        original.setItemName("Vitamin C");
        original.setBatchNo("B-1");
        original.setQuantity(2);
        original.setMrp(new BigDecimal("112.00"));
        original.setTaxPercent(new BigDecimal("12.00"));
        original.setCgstAmount(new BigDecimal("12.00"));
        original.setSgstAmount(new BigDecimal("12.00"));
        original.setTaxAmount(new BigDecimal("24.00"));
        original.setNetAmount(new BigDecimal("224.00"));

        SaleReturnItem returnItem = SalesReturnController.buildReturnItem(original, 1, 0);

        assertEquals(new BigDecimal("112.00"), returnItem.getNetAmount());
        assertEquals(new BigDecimal("12.00"), returnItem.getTaxAmount());
        assertEquals(new BigDecimal("6.00"), returnItem.getCgstAmount());
        assertEquals(new BigDecimal("6.00"), returnItem.getSgstAmount());
        assertEquals(new BigDecimal("112.00"), returnItem.getMrp());
    }

    @Test
    void buildReturnItemScalesPartialLineAmountsProportionally() {
        SaleItem original = new SaleItem();
        original.setId(12);
        original.setItemId(102);
        original.setItemName("Syrup");
        original.setBatchNo("B-2");
        original.setQuantity(3);
        original.setMrp(new BigDecimal("37.50"));
        original.setTaxPercent(new BigDecimal("5.00"));
        original.setCgstAmount(new BigDecimal("2.51"));
        original.setSgstAmount(new BigDecimal("2.51"));
        original.setTaxAmount(new BigDecimal("5.02"));
        original.setNetAmount(new BigDecimal("80.99"));

        SaleReturnItem returnItem = SalesReturnController.buildReturnItem(original, 1, 0);

        assertEquals(new BigDecimal("27.00"), returnItem.getNetAmount());
        assertEquals(new BigDecimal("1.68"), returnItem.getTaxAmount());
        assertEquals(new BigDecimal("0.84"), returnItem.getCgstAmount());
        assertEquals(new BigDecimal("0.84"), returnItem.getSgstAmount());
    }

    @Test
    void isPartialReturnUsesOriginalInvoiceQuantitiesNotRemainingUiRows() {
        SaleInvoice invoice = new SaleInvoice();
        SaleItem original = new SaleItem();
        original.setQuantity(2);
        invoice.setItems(java.util.List.of(original));

        SaleReturnItem returnItem = new SaleReturnItem();
        returnItem.setQuantity(1);

        assertTrue(SalesReturnController.isPartialReturn(invoice, java.util.List.of(returnItem)));
    }

    @Test
    void isPartialReturnMarksFullReturnWhenReturnedQtyMatchesSoldQty() {
        SaleInvoice invoice = new SaleInvoice();
        SaleItem original = new SaleItem();
        original.setQuantity(2);
        invoice.setItems(java.util.List.of(original));

        SaleReturnItem returnItem = new SaleReturnItem();
        returnItem.setQuantity(2);

        assertFalse(SalesReturnController.isPartialReturn(invoice, java.util.List.of(returnItem)));
    }

    @Test
    void isPartialReturnIncludesFreeQuantityInFullReturnCalculation() {
        SaleInvoice invoice = new SaleInvoice();
        SaleItem original = new SaleItem();
        original.setQuantity(10);
        original.setFreeQuantity(1);
        invoice.setItems(java.util.List.of(original));

        SaleReturnItem returnItem = new SaleReturnItem();
        returnItem.setQuantity(10);
        returnItem.setFreeQuantity(0); // Only returned billed, kept free

        assertTrue(SalesReturnController.isPartialReturn(invoice, java.util.List.of(returnItem)));

        returnItem.setFreeQuantity(1);
        assertFalse(SalesReturnController.isPartialReturn(invoice, java.util.List.of(returnItem)));
    }
}
