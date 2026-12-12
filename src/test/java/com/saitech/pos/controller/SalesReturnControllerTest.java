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

    @org.junit.jupiter.api.BeforeAll
    static void init() {
        com.saitech.pos.util.TenantContext.setCurrentTenantId(1);
    }

    @org.junit.jupiter.api.AfterAll
    static void cleanup() {
        com.saitech.pos.util.TenantContext.clear();
    }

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
    void returnQuantityUsesNetPiecesForPackSizedItems() {
        SaleItem original = new SaleItem();
        original.setQuantity(1);
        original.setUnitRatio(new BigDecimal("7"));
        original.setNetAmount(new BigDecimal("7.00"));

        SaleReturnItem returnItem = SalesReturnController.buildReturnItem(original, 1, 0);

        assertEquals(7, original.getTotalPieces());
        assertEquals(7, returnItem.getTotalPieces());
    }

    @Test
    void partialReturnComparisonUsesNetPieces() {
        SaleInvoice invoice = new SaleInvoice();
        SaleItem original = new SaleItem();
        original.setQuantity(1);
        original.setUnitRatio(new BigDecimal("7"));
        invoice.setItems(java.util.List.of(original));

        SaleReturnItem returned = new SaleReturnItem();
        returned.setQuantity(0);
        returned.setLooseQuantity(6);
        returned.setUnitRatio(new BigDecimal("7"));

        assertTrue(SalesReturnController.isPartialReturn(invoice, java.util.List.of(returned)));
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
    void buildReturnItemPreservesIgstForInterstateLines() {
        SaleItem original = new SaleItem();
        original.setId(13);
        original.setItemId(103);
        original.setItemName("Interstate Supply");
        original.setBatchNo("B-3");
        original.setQuantity(2);
        original.setMrp(new BigDecimal("118.00"));
        original.setTaxPercent(new BigDecimal("18.00"));
        original.setIgstAmount(new BigDecimal("36.00"));
        original.setTaxAmount(new BigDecimal("36.00"));
        original.setNetAmount(new BigDecimal("236.00"));
        original.setInterstate(true);

        SaleReturnItem returnItem = SalesReturnController.buildReturnItem(original, 1, 0);

        assertEquals(new BigDecimal("118.00"), returnItem.getNetAmount());
        assertEquals(new BigDecimal("18.00"), returnItem.getTaxAmount());
        assertEquals(0, returnItem.getCgstAmount().compareTo(BigDecimal.ZERO));
        assertEquals(0, returnItem.getSgstAmount().compareTo(BigDecimal.ZERO));
        assertEquals(new BigDecimal("18.00"), returnItem.getIgstAmount());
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

    @Test
    void buildReturnItemFallbackModeUsesTaxCalculationService() {
        // Fallback mode is triggered when netAmount is 0 or null
        SaleItem original = new SaleItem();
        original.setId(14);
        original.setItemId(104);
        original.setItemName("Fallback Item");
        original.setQuantity(2);
        original.setItemPrice(new BigDecimal("100.00")); // Base price before tax
        original.setTaxPercent(new BigDecimal("18.00"));
        original.setNetAmount(BigDecimal.ZERO); // Trigger fallback
        original.setInterstate(false);

        SaleReturnItem returnItem = SalesReturnController.buildReturnItem(original, 1, 0);

        // Price * Qty = 100.00 * 1 = 100.00
        // Tax = 100.00 * 18% = 18.00
        // CGST = 9.00, SGST = 9.00
        // Net = 118.00
        assertEquals(new BigDecimal("100.00"), returnItem.getTaxableValue());
        assertEquals(new BigDecimal("18.00"), returnItem.getTaxAmount());
        assertEquals(new BigDecimal("9.00"), returnItem.getCgstAmount());
        assertEquals(new BigDecimal("9.00"), returnItem.getSgstAmount());
        assertEquals(new BigDecimal("118.00"), returnItem.getNetAmount());
    }

    @Test
    void buildReturnItemFallbackModeHandlesRoundingEdgeCases() {
        SaleItem original = new SaleItem();
        original.setQuantity(2);
        original.setItemPrice(new BigDecimal("10.05")); // Base price before tax
        original.setTaxPercent(new BigDecimal("5.00"));
        original.setNetAmount(BigDecimal.ZERO); // Trigger fallback
        original.setInterstate(false);

        SaleReturnItem returnItem = SalesReturnController.buildReturnItem(original, 1, 0);

        // Price = 10.05
        // Tax = 10.05 * 5% = 0.5025 -> 0.50
        // CGST = 0.50 / 2 = 0.25, SGST = 0.50 - 0.25 = 0.25
        // Net = 10.05 + 0.50 = 10.55
        assertEquals(new BigDecimal("10.05"), returnItem.getTaxableValue());
        assertEquals(new BigDecimal("0.50"), returnItem.getTaxAmount());
        assertEquals(new BigDecimal("0.25"), returnItem.getCgstAmount());
        assertEquals(new BigDecimal("0.25"), returnItem.getSgstAmount());
        assertEquals(new BigDecimal("10.55"), returnItem.getNetAmount());
    }

    @Test
    void buildReturnItemZeroesRefundWhenOnlyFreePromotionalUnitsReturned() {
        SaleItem bogoOriginal = new SaleItem();
        bogoOriginal.setId(21);
        bogoOriginal.setItemId(301);
        bogoOriginal.setItemName("BOGO Shirt");
        bogoOriginal.setQuantity(1);
        bogoOriginal.setFreeQuantity(1);
        bogoOriginal.setUnitRatio(BigDecimal.ONE);
        bogoOriginal.setItemPrice(new BigDecimal("952.38"));
        bogoOriginal.setTaxableValue(new BigDecimal("952.38"));
        bogoOriginal.setCgstAmount(new BigDecimal("23.81"));
        bogoOriginal.setSgstAmount(new BigDecimal("23.81"));
        bogoOriginal.setTaxAmount(new BigDecimal("47.62"));
        bogoOriginal.setNetAmount(new BigDecimal("1000.00"));
        bogoOriginal.setTaxPercent(new BigDecimal("5.00"));

        // 1) Returning ONLY the free unit restores stock (freeQty=1) but refunds Rs. 0.00
        SaleReturnItem freeOnly = SalesReturnController.buildReturnItem(bogoOriginal, 0, 1);
        assertEquals(0, freeOnly.getQuantity());
        assertEquals(1, freeOnly.getFreeQuantity());
        assertEquals(BigDecimal.ZERO, freeOnly.getTaxableValue());
        assertEquals(BigDecimal.ZERO, freeOnly.getTaxAmount());
        assertEquals(BigDecimal.ZERO, freeOnly.getNetAmount());

        // 2) Returning the full BOGO pair (1 paid + 1 free = 2/2 pieces) refunds 100% (Rs. 1000.00)
        SaleReturnItem fullPair = SalesReturnController.buildReturnItem(bogoOriginal, 1, 1);
        assertEquals(new BigDecimal("952.38"), fullPair.getTaxableValue());
        assertEquals(new BigDecimal("47.62"), fullPair.getTaxAmount());
        assertEquals(new BigDecimal("1000.00"), fullPair.getNetAmount());

        // 3) Returning paid unit while keeping free unit (1/2 pieces) prorates to 50% (Rs. 500.00)
        SaleReturnItem paidOnly = SalesReturnController.buildReturnItem(bogoOriginal, 1, 0);
        assertEquals(new BigDecimal("500.00"), paidOnly.getNetAmount());
    }
}
