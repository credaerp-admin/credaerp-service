package com.saitech.pos.controller;

import com.saitech.pos.model.PurchaseItem;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class PurchaseReturnControllerTest {

    @Test
    void testPurchaseItemWrapperCalculation() {
        PurchaseItem item = new PurchaseItem();
        item.setQuantity(5);
        item.setAvailableQuantity(3);
        item.setPurchaseRate(new BigDecimal("100.00"));
        item.setTaxPercent(new BigDecimal("18.00"));
        
        PurchaseReturnController.PurchaseItemWrapper wrapper = new PurchaseReturnController.PurchaseItemWrapper(item);
        wrapper.setReturnQty(2);
        wrapper.calculateNetAmount();

        // 100 * 2 = 200 (Base)
        // 200 * 0.18 = 36 (Tax)
        // 200 + 36 = 236 (Net)
        
        assertEquals(new BigDecimal("236.00"), wrapper.getNetAmount());
        assertEquals(new BigDecimal("36.00"), wrapper.getTaxAmount());
        assertEquals(3, wrapper.getAvailableQty());
    }

    @Test
    void testPurchaseItemWrapperWithFractionalTax() {
        PurchaseItem item = new PurchaseItem();
        item.setQuantity(4);
        item.setAvailableQuantity(1);
        item.setPurchaseRate(new BigDecimal("105.50"));
        item.setTaxPercent(new BigDecimal("12.00"));
        
        PurchaseReturnController.PurchaseItemWrapper wrapper = new PurchaseReturnController.PurchaseItemWrapper(item);
        wrapper.setReturnQty(1);
        wrapper.calculateNetAmount();

        // 105.50 * 0.12 = 12.66
        // 105.50 + 12.66 = 118.16
        
        assertEquals(new BigDecimal("118.16"), wrapper.getNetAmount());
        assertEquals(new BigDecimal("12.66"), wrapper.getTaxAmount());
        assertEquals(1, wrapper.getAvailableQty());
    }

    @Test
    void testPurchaseItemWrapperWithFreeReturn() {
        PurchaseItem item = new PurchaseItem();
        item.setQuantity(10);
        item.setAvailableQuantity(10);
        item.setFreeQuantity(1);
        item.setEligibleFreeQty(1);
        item.setPurchaseRate(new BigDecimal("100.00"));
        item.setTaxPercent(new BigDecimal("0.00"));

        PurchaseReturnController.PurchaseItemWrapper wrapper = new PurchaseReturnController.PurchaseItemWrapper(item);
        wrapper.setReturnQty(5);
        wrapper.setReturnFreeQty(1);
        wrapper.calculateNetAmount();

        // 100 * 5 = 500 (Base)
        // Free quantity doesn't affect netAmount calculation
        assertEquals(new BigDecimal("500.00"), wrapper.getNetAmount());
        assertEquals(5, wrapper.getReturnQty());
        assertEquals(1, wrapper.getReturnFreeQty());
        assertEquals(1, wrapper.getEligibleFreeQty());
    }

    @Test
    void testPurchaseItemWrapperUsesIgstForInterstateFallback() {
        PurchaseItem item = new PurchaseItem();
        item.setQuantity(2);
        item.setAvailableQuantity(2);
        item.setPurchaseRate(new BigDecimal("100.00"));
        item.setTaxPercent(new BigDecimal("18.00"));
        item.setInterstate(true);

        PurchaseReturnController.PurchaseItemWrapper wrapper = new PurchaseReturnController.PurchaseItemWrapper(item);
        wrapper.setReturnQty(1);
        wrapper.calculateNetAmount();

        assertEquals(new BigDecimal("118.00"), wrapper.getNetAmount());
        assertEquals(new BigDecimal("18.00"), wrapper.getTaxAmount());
        assertEquals(0, wrapper.getCgstAmount().compareTo(BigDecimal.ZERO));
        assertEquals(0, wrapper.getSgstAmount().compareTo(BigDecimal.ZERO));
        assertEquals(new BigDecimal("18.00"), wrapper.getIgstAmount());
    }

    @Test
    void testPurchaseItemWrapperSupportsFractionalHalfKgReturn() {
        PurchaseItem item = new PurchaseItem();
        item.setQuantity(0);
        item.setLooseQuantity(500); // 0.50 KGS
        item.setUnitRatio(new BigDecimal("1000"));
        item.setAvailableQuantity(0);
        item.setAvailableBaseUnits(500);
        item.setPhysicalStock(500);
        item.setPurchaseRate(new BigDecimal("400.00"));
        item.setTaxPercent(new BigDecimal("5.00"));
        item.setCgstAmount(new BigDecimal("5.00"));
        item.setSgstAmount(new BigDecimal("5.00"));
        item.setTaxAmount(new BigDecimal("10.00"));
        item.setNetAmount(new BigDecimal("210.00"));

        PurchaseReturnController.PurchaseItemWrapper wrapper = new PurchaseReturnController.PurchaseItemWrapper(item);
        assertTrue(wrapper.isDecimalMeasurement());
        assertEquals("0.5", wrapper.getAvailableDisplay());
        assertEquals("0.5", wrapper.getPhysicalStockDisplay());

        // Partial 0.25 KGS return out of 0.50 KGS billed line
        assertNull(wrapper.applyReturnQtyInput("0.25"));
        assertEquals(0, wrapper.getReturnQty());
        assertEquals(250, wrapper.getReturnLooseQty());
        assertTrue(wrapper.hasReturnQuantity());
        assertEquals("0.25", wrapper.getReturnQtyInputDisplay());
        assertEquals(new BigDecimal("100.00"), wrapper.getTaxableValue());
        assertEquals(new BigDecimal("5.00"), wrapper.getTaxAmount());
        assertEquals(new BigDecimal("105.00"), wrapper.getNetAmount());

        // Full 0.50 KGS return matches exact original net & tax
        assertNull(wrapper.applyReturnQtyInput("0.50"));
        assertEquals(0, wrapper.getReturnQty());
        assertEquals(500, wrapper.getReturnLooseQty());
        assertEquals(new BigDecimal("200.00"), wrapper.getTaxableValue());
        assertEquals(new BigDecimal("10.00"), wrapper.getTaxAmount());
        assertEquals(new BigDecimal("210.00"), wrapper.getNetAmount());
    }

    @Test
    void testPurchaseItemWrapperMixedWholeAndFractionalKgClamping() {
        PurchaseItem item = new PurchaseItem();
        item.setQuantity(100);
        item.setLooseQuantity(750); // 100.75 KGS
        item.setUnitRatio(new BigDecimal("1000"));
        item.setAvailableQuantity(100);
        item.setAvailableBaseUnits(100750);
        item.setPhysicalStock(50250); // Only 50.25 KGS remaining on shelf
        item.setPurchaseRate(new BigDecimal("200.00"));
        item.setTaxPercent(new BigDecimal("5.00"));

        PurchaseReturnController.PurchaseItemWrapper wrapper = new PurchaseReturnController.PurchaseItemWrapper(item);
        assertEquals("100.75", wrapper.getAvailableDisplay());
        assertEquals("50.25", wrapper.getPhysicalStockDisplay());

        // Return 10.25 KGS within stock -> 10 whole + 250 loose
        assertNull(wrapper.applyReturnQtyInput("10.25"));
        assertEquals(10, wrapper.getReturnQty());
        assertEquals(250, wrapper.getReturnLooseQty());
        assertEquals("10.25", wrapper.getReturnQtyInputDisplay());
        // 10.25 * 200 = 2050.00 + 5% (102.50) = 2152.50
        assertEquals(new BigDecimal("2050.00"), wrapper.getTaxableValue());
        assertEquals(new BigDecimal("102.50"), wrapper.getTaxAmount());
        assertEquals(new BigDecimal("2152.50"), wrapper.getNetAmount());

        // Request 60 KGS -> clamped to physical stock 50.25 KGS
        String[] warning = wrapper.applyReturnQtyInput("60");
        assertNotNull(warning);
        assertEquals("Stock Shortage", warning[0]);
        assertEquals(50, wrapper.getReturnQty());
        assertEquals(250, wrapper.getReturnLooseQty());
        assertEquals("50.25", wrapper.getReturnQtyInputDisplay());
    }

    @Test
    void testDebitNoteItemWrapperSupportsFractionalKgAndClamping() {
        PurchaseItem halfKgItem = new PurchaseItem();
        halfKgItem.setQuantity(0);
        halfKgItem.setLooseQuantity(500);
        halfKgItem.setUnitRatio(new BigDecimal("1000"));
        halfKgItem.setAvailableQuantity(0);
        halfKgItem.setAvailableBaseUnits(500);
        halfKgItem.setPurchaseRate(new BigDecimal("400.00"));
        halfKgItem.setTaxPercent(new BigDecimal("5.00"));

        DebitNoteController.DebitItemWrapper wrapper = new DebitNoteController.DebitItemWrapper(halfKgItem);
        assertTrue(wrapper.isDecimalMeasurement());
        assertEquals("0.5", wrapper.getAvailableDisplay());

        // 0.25 KGS * Rs. 400 = 100.00 + 5% tax (5.00) = 105.00
        assertNull(wrapper.applyDebitQtyInput("0.25"));
        assertEquals(0, wrapper.getDebitQty());
        assertEquals(250, wrapper.getDebitLooseQty());
        assertTrue(wrapper.hasDebitQuantity());
        assertEquals("0.25", wrapper.getDebitQtyInputDisplay());
        assertEquals(new BigDecimal("100.00"), wrapper.getTaxableValue());
        assertEquals(new BigDecimal("5.00"), wrapper.getTaxAmount());
        assertEquals(new BigDecimal("105.00"), wrapper.getDebitAmount());

        // Over-limit clamped cleanly to 0.5 KGS
        String[] warning = wrapper.applyDebitQtyInput("1.00");
        assertNotNull(warning);
        assertEquals("Limit Exceeded", warning[0]);
        assertEquals(0, wrapper.getDebitQty());
        assertEquals(500, wrapper.getDebitLooseQty());
        assertEquals("0.5", wrapper.getDebitQtyInputDisplay());
        assertEquals(new BigDecimal("210.00"), wrapper.getDebitAmount());
    }
}
