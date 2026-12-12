package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.service.TaxCalculationService;
import com.saitech.pos.util.Capabilities;
import com.saitech.pos.util.GstComplianceUtil;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class POSControllerPaymentLogicTest {

    @Test
    void computeInvoiceNetAmountIgnoresAdvanceOrderPrepayment() {
        assertEquals(new BigDecimal("80.00"), POSController.computeInvoiceNetAmount(
                new BigDecimal("80.00"), BigDecimal.ZERO, BigDecimal.ZERO));
        assertEquals(new BigDecimal("75.00"), POSController.computeInvoiceNetAmount(
                new BigDecimal("80.00"), new BigDecimal("5.00"), BigDecimal.ZERO));
    }

    @Test
    void resetBillStateClearsActiveAdvanceAmount() throws Exception {
        POSController controller = new POSController();

        Field advanceField = POSController.class.getDeclaredField("activeAdvanceAmountPaid");
        advanceField.setAccessible(true);
        advanceField.set(controller, new BigDecimal("20.00"));

        Method resetBillState = POSController.class.getDeclaredMethod("resetBillState");
        resetBillState.setAccessible(true);
        resetBillState.invoke(controller);

        assertEquals(BigDecimal.ZERO, advanceField.get(controller));
    }

    @Test
    void recalculateCartLinesPreservesFlatAndSchemeDiscountsWithCashDiscount() {
        SaleItem item = new SaleItem();
        item.setItemId(10);
        item.setItemName("Vitamin C");
        item.setQuantity(2);
        item.setUnitRatio(BigDecimal.ONE);
        item.setMrp(new BigDecimal("500.00")); // Gross 1000.00
        item.setDiscountPercent(new BigDecimal("5.00"));
        item.setSchemeDiscountPercent(new BigDecimal("10.00")); // Higher than manual 5% -> 100.00
        item.setFlatDiscount(new BigDecimal("100.00")); // + Flat 100.00 -> after item disc = 800.00
        item.setTaxPercent(new BigDecimal("12.00"));
        item.setGstSupplyCategory(GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);

        try (MockedStatic<Capabilities> caps = Mockito.mockStatic(Capabilities.class)) {
            caps.when(Capabilities::supportsVariants).thenReturn(false);

            POSController.CartTotalsSummary summary = POSController.recalculateCartLines(
                    List.of(item),
                    new BigDecimal("50.00"), // Cash discount -> final net = 750.00
                    false,
                    new TaxCalculationService());

            assertEquals(new BigDecimal("1000.00"), summary.totalGrossMrp());
            assertEquals(new BigDecimal("750.00"), summary.totalNet());
            assertEquals(0, new BigDecimal("250.00").compareTo(item.getDiscountAmount()));
            assertEquals(new BigDecimal("750.00"), item.getNetAmount());
        }
    }

    @Test
    void recalculateCartLinesReevaluatesApparelGstSlabAfterPromotionDiscount() {
        // MRP 2800 (> 2500 -> initially 18%), after Rs. 400 flat promo net = 2400 (<= 2500 -> flips to 5%)
        SaleItem jacket = new SaleItem();
        jacket.setItemId(20);
        jacket.setItemName("Denim Jacket");
        jacket.setHsnCode("6203");
        jacket.setQuantity(1);
        jacket.setUnitRatio(BigDecimal.ONE);
        jacket.setMrp(new BigDecimal("2800.00"));
        jacket.setFlatDiscount(new BigDecimal("400.00"));
        jacket.setTaxPercent(new BigDecimal("18.00"));
        jacket.setGstSupplyCategory(GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);

        CompanySettings apparelSettings = new CompanySettings();
        apparelSettings.setApparelGstSlabEnabled(true);
        apparelSettings.setApparelSlabThreshold(new BigDecimal("2500.00"));
        apparelSettings.setApparelLowerTaxPercent(new BigDecimal("5.00"));
        apparelSettings.setApparelHigherTaxPercent(new BigDecimal("18.00"));

        try (MockedStatic<Capabilities> caps = Mockito.mockStatic(Capabilities.class);
             MockedStatic<CompanySettingsDAO> csDao = Mockito.mockStatic(CompanySettingsDAO.class)) {
            caps.when(Capabilities::supportsVariants).thenReturn(true);
            csDao.when(CompanySettingsDAO::getCachedSettings).thenReturn(apparelSettings);

            POSController.CartTotalsSummary summary = POSController.recalculateCartLines(
                    List.of(jacket),
                    BigDecimal.ZERO,
                    false,
                    new TaxCalculationService());

            assertEquals(new BigDecimal("5.00"), jacket.getTaxPercent());
            assertEquals(new BigDecimal("2400.00"), summary.totalNet());

            // Also verify BOGO free unit halves effective price per supplied garment:
            // MRP 3000 with qty=1, freeQty=1 -> Rs. 3000 / 2 pcs = Rs. 1500/pc -> 5% slab
            SaleItem bogoKurta = new SaleItem();
            bogoKurta.setItemId(21);
            bogoKurta.setItemName("Silk Kurta");
            bogoKurta.setHsnCode("6204");
            bogoKurta.setQuantity(1);
            bogoKurta.setFreeQuantity(1);
            bogoKurta.setUnitRatio(BigDecimal.ONE);
            bogoKurta.setMrp(new BigDecimal("3000.00"));
            bogoKurta.setTaxPercent(new BigDecimal("18.00"));
            bogoKurta.setGstSupplyCategory(GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);

            POSController.recalculateCartLines(List.of(bogoKurta), BigDecimal.ZERO, true, new TaxCalculationService());
            assertEquals(new BigDecimal("5.00"), bogoKurta.getTaxPercent());
            assertEquals(new BigDecimal("3000.00"), bogoKurta.getNetAmount());
        }
    }

    @Test
    void walkInCustomerIsDistinctFromNullAndBlockedFromCreditCheckout() {
        com.saitech.pos.model.Customer walkIn = CustomerSelectController.createWalkInCustomer();
        assertEquals(0, walkIn.getId());
        assertEquals("Walk-in Customer", walkIn.getName());
        assertEquals("RETAIL", walkIn.getCustomerType());

        // Cash / UPI / Card allowed for Walk-in
        List<com.saitech.pos.model.SalePayment> cashPayments = List.of(
                new com.saitech.pos.model.SalePayment("Cash", new BigDecimal("500.00"), null, null, null));
        assertEquals(null, POSController.validateWalkInCheckoutRestrictions(walkIn, cashPayments));

        // Credit blocked for Walk-in (id == 0)
        List<com.saitech.pos.model.SalePayment> creditPayments = List.of(
                new com.saitech.pos.model.SalePayment("Credit", new BigDecimal("500.00"), null, null, null));
        assertEquals(
                "Please select a registered customer before billing on Credit.",
                POSController.validateWalkInCheckoutRestrictions(walkIn, creditPayments));

        // Credit allowed once registered customer (id > 0) is selected
        com.saitech.pos.model.Customer registered = new com.saitech.pos.model.Customer();
        registered.setId(42);
        assertEquals(null, POSController.validateWalkInCheckoutRestrictions(registered, creditPayments));
    }
}
