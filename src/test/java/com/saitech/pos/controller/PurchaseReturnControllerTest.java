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
}
