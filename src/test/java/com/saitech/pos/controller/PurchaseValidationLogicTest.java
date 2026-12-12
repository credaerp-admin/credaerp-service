package com.saitech.pos.controller;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PurchaseValidationLogicTest {

    @Test
    void rejectsSilentBadValues() {
        assertThrows(IllegalArgumentException.class,
                () -> PurchaseController.parseRequiredPositiveInt("0", "Quantity"));
        assertThrows(IllegalArgumentException.class,
                () -> PurchaseController.parseOptionalNonNegativeInt("-1", "Free quantity"));
        assertThrows(IllegalArgumentException.class,
                () -> PurchaseController.parseRequiredPositiveBigDecimal("0", "Purchase rate"));
        assertThrows(IllegalArgumentException.class,
                () -> PurchaseController.parseOptionalPercent("105", "Discount percent"));
        assertThrows(IllegalArgumentException.class,
                () -> PurchaseController.parseOptionalNonNegativeBigDecimal("-5", "CGST percent"));
    }

    @Test
    void acceptsValidValues() {
        assertEquals(10, PurchaseController.parseRequiredPositiveInt("10", "Quantity"));
        assertEquals(0, PurchaseController.parseOptionalNonNegativeInt("", "Free quantity"));
        assertEquals(new BigDecimal("10.50"),
                PurchaseController.parseRequiredPositiveBigDecimal("10.50", "Purchase rate"));
        assertEquals(new BigDecimal("18.00"),
                PurchaseController.parseOptionalPercent("18.00", "Discount percent"));
    }

    @Test
    void calculatesPurchaseRateFromMrpDiscount() {
        // MRP 100, 20% discount, 0% GST → ex-GST rate = 100 × 0.80 / 1.00 = 80.00
        assertEquals(new BigDecimal("80.00"),
                PurchaseController.calculatePurchaseRateFromMrp(new BigDecimal("100.00"), new BigDecimal("20.00"), BigDecimal.ZERO));

        // MRP 300, 0% discount, 5% GST → ex-GST rate = 300 / 1.05 = 285.71
        // Net rate (what user sees) = 300.00 (no discount applied)
        assertEquals(new BigDecimal("285.71"),
                PurchaseController.calculatePurchaseRateFromMrp(new BigDecimal("300.00"), BigDecimal.ZERO, new BigDecimal("5.00")));

        // MRP 300, 25% discount, 5% GST → ex-GST rate = 300 × 0.75 / 1.05 = 214.29
        // Net rate (what user sees in green) = 225.00
        assertEquals(new BigDecimal("214.29"),
                PurchaseController.calculatePurchaseRateFromMrp(new BigDecimal("300.00"), new BigDecimal("25.00"), new BigDecimal("5.00")));

        // resolvePurchaseRate: explicit rate takes priority
        assertEquals(new BigDecimal("88.50"),
                PurchaseController.resolvePurchaseRate("88.50", new BigDecimal("100.00"), new BigDecimal("10.00"), BigDecimal.ZERO));

        // resolvePurchaseRate: derive from MRP when no rate given
        assertEquals(new BigDecimal("90.00"),
                PurchaseController.resolvePurchaseRate("", new BigDecimal("100.00"), new BigDecimal("10.00"), BigDecimal.ZERO));
    }

    @Test
    void netRateFromMrpIsInclusiveAmount() {
        // netRate = MRP × (1 - disc%) — this is what the user sees (GST-inclusive)
        // MRP 300, 25% discount → 300 × 0.75 = 225.00
        assertEquals(new BigDecimal("225.00"),
                PurchaseController.netRateFromMrp(new BigDecimal("300.00"), new BigDecimal("25.00")));

        // MRP 300, no discount → 300.00
        assertEquals(new BigDecimal("300.00"),
                PurchaseController.netRateFromMrp(new BigDecimal("300.00"), BigDecimal.ZERO));

        // Verify: ex-GST rate + 5% GST = inclusive net rate
        // 214.29 × 1.05 = 225.00 ✓
        BigDecimal exGst = PurchaseController.calculatePurchaseRateFromMrp(
                new BigDecimal("300.00"), new BigDecimal("25.00"), new BigDecimal("5.00"));
        BigDecimal reconstructed = exGst.multiply(new BigDecimal("1.05")).setScale(2, java.math.RoundingMode.HALF_UP);
        assertEquals(new BigDecimal("225.00"), reconstructed);
    }

    @Test
    void verifiesPharmacyPackItemCalculation() {
        // Dolo 650: MRP 32.28, 30% disc -> Net Rate 22.60, 5% GST -> Pur Rate 21.52
        BigDecimal purchaseRate = PurchaseController.resolvePurchaseRate(
                "22.60", new BigDecimal("32.28"), new BigDecimal("30.00"), new BigDecimal("5.00"));
        assertEquals(new BigDecimal("21.52"), purchaseRate);

        com.saitech.pos.service.TaxCalculationService taxService = new com.saitech.pos.service.TaxCalculationService();
        com.saitech.pos.service.TaxCalculationService.TaxBreakdown breakdown = taxService.calculate(
                purchaseRate, new BigDecimal("5.00"), false, false, BigDecimal.ZERO);

        assertEquals(new BigDecimal("0.54"), breakdown.getCgst());
        assertEquals(new BigDecimal("0.54"), breakdown.getSgst());
        assertEquals(new BigDecimal("22.60"), breakdown.getNetAmount());
    }

    @Test
    void verifiesPtrAndTradeDiscountCalculation() {
        // Branded/Ethical Pharma standard:
        // PTR = 24.60, Trade Discount = 5%, GST = 5%
        BigDecimal ptr = new BigDecimal("24.60");
        BigDecimal tradeDisc = new BigDecimal("5.00");
        BigDecimal taxPercent = new BigDecimal("5.00");

        // Taxable rate ex-GST = 24.60 × (1 - 0.05) = 23.37
        BigDecimal purchaseRate = PurchaseController.resolvePurchaseRate("", ptr, tradeDisc, new BigDecimal("32.28"), BigDecimal.ZERO, taxPercent);
        assertEquals(new BigDecimal("23.37"), purchaseRate);

        com.saitech.pos.service.TaxCalculationService taxService = new com.saitech.pos.service.TaxCalculationService();
        com.saitech.pos.service.TaxCalculationService.TaxBreakdown breakdown = taxService.calculate(
                purchaseRate, taxPercent, false, false, BigDecimal.ZERO);

        assertEquals(new BigDecimal("0.58"), breakdown.getCgst());
        assertEquals(new BigDecimal("0.58"), breakdown.getSgst());
        assertEquals(new BigDecimal("24.53"), breakdown.getNetAmount());
    }

    @Test
    void verifiesPurchaseItemPtrPersistenceMapping() {
        com.saitech.pos.model.PurchaseItem pi = new com.saitech.pos.model.PurchaseItem();
        pi.setPtr(new BigDecimal("24.60"));
        pi.setDiscountPercent(new BigDecimal("5.00"));
        pi.setPurchaseRate(new BigDecimal("23.37"));
        pi.setQuantity(10);
        pi.setFreeQuantity(1);

        assertEquals(new BigDecimal("24.60"), pi.getPtr());
        assertEquals(new BigDecimal("5.00"), pi.getDiscountPercent());
        assertEquals(new BigDecimal("23.37"), pi.getPurchaseRate());
    }

    @Test
    void updatesLineItemDiscountWithoutCompoundingCostRate() {
        assertEquals(BigDecimal.ZERO, PurchaseController.parseEditableDiscountPercent(""));
        assertEquals(BigDecimal.ZERO, PurchaseController.parseEditableDiscountPercent("-"));
        assertEquals(new BigDecimal("10"), PurchaseController.parseEditableDiscountPercent("10%"));
        assertEquals(new BigDecimal("12.5"), PurchaseController.parseEditableDiscountPercent(" 12.5 "));
        assertThrows(IllegalArgumentException.class, () -> PurchaseController.parseEditableDiscountPercent("-5"));
        assertThrows(IllegalArgumentException.class, () -> PurchaseController.parseEditableDiscountPercent("101"));

        com.saitech.pos.model.PurchaseItem pi = new com.saitech.pos.model.PurchaseItem();
        pi.setPurchaseRate(new BigDecimal("200.00")); // simulates item even if ptr wasn't set yet

        PurchaseController.applyLineItemDiscountPercent(pi, new BigDecimal("10"));
        assertEquals(new BigDecimal("200.00"), pi.getPtr());
        assertEquals(new BigDecimal("10.00"), pi.getDiscountPercent());
        assertEquals(new BigDecimal("180.00"), pi.getPurchaseRate());

        // Subsequent inline edit from 10% -> 5% must recalculate from original Cost Rate 200.00 -> 190.00
        PurchaseController.applyLineItemDiscountPercent(pi, new BigDecimal("5"));
        assertEquals(new BigDecimal("200.00"), pi.getPtr());
        assertEquals(new BigDecimal("5.00"), pi.getDiscountPercent());
        assertEquals(new BigDecimal("190.00"), pi.getPurchaseRate());

        // Clearing discount back to 0% restores Pur. Rate to 200.00
        PurchaseController.applyLineItemDiscountPercent(pi, BigDecimal.ZERO);
        assertEquals(new BigDecimal("0.00"), pi.getDiscountPercent());
        assertEquals(new BigDecimal("200.00"), pi.getPurchaseRate());
    }
}
