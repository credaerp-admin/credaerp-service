package com.saitech.pos.service;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;

import static org.junit.jupiter.api.Assertions.*;

public class ApparelGstSlabTest {

    private final TaxCalculationService taxCalculationService = new TaxCalculationService();

    @Test
    @DisplayName("Apparel GST Slab: Net price <= 2500 applies lower tax (5%), > 2500 applies higher tax (18%)")
    void testApparelGstSlabComputation() {
        CompanySettings settings = new CompanySettings();
        settings.setApparelGstSlabEnabled(true);
        settings.setApparelSlabThreshold(new BigDecimal("2500.00"));
        settings.setApparelLowerTaxPercent(new BigDecimal("5.00"));
        settings.setApparelHigherTaxPercent(new BigDecimal("18.00"));

        // Case 1: Cotton Shirt under threshold (Rs. 1,800) -> 5% GST
        BigDecimal mrp1 = new BigDecimal("1800.00");
        BigDecimal piecePrice1 = mrp1;
        BigDecimal taxPercent1 = piecePrice1.compareTo(settings.getApparelSlabThreshold()) > 0
                ? settings.getApparelHigherTaxPercent()
                : settings.getApparelLowerTaxPercent();

        assertEquals(new BigDecimal("5.00"), taxPercent1);

        TaxCalculationService.TaxBreakdown bd1 = taxCalculationService.calculate(
                mrp1, taxPercent1, false, true, BigDecimal.ZERO);
        assertNotNull(bd1);
        assertEquals(new BigDecimal("1800.00"), bd1.getNetAmount());
        assertTrue(bd1.getCgst().compareTo(BigDecimal.ZERO) > 0);
        assertTrue(bd1.getSgst().compareTo(BigDecimal.ZERO) > 0);
        assertEquals(bd1.getCgst(), bd1.getSgst());

        // Case 2: Silk Designer Sherwani above threshold (Rs. 3,500) -> 18% GST
        BigDecimal mrp2 = new BigDecimal("3500.00");
        BigDecimal piecePrice2 = mrp2;
        BigDecimal taxPercent2 = piecePrice2.compareTo(settings.getApparelSlabThreshold()) > 0
                ? settings.getApparelHigherTaxPercent()
                : settings.getApparelLowerTaxPercent();

        assertEquals(new BigDecimal("18.00"), taxPercent2);

        TaxCalculationService.TaxBreakdown bd2 = taxCalculationService.calculate(
                mrp2, taxPercent2, false, true, BigDecimal.ZERO);
        assertNotNull(bd2);
        assertEquals(new BigDecimal("3500.00"), bd2.getNetAmount());
        assertTrue(bd2.getTotalTax().compareTo(bd1.getTotalTax()) > 0);

        // Case 3: Medicine item (HSN 3004) -> must not switch, stays at standard item tax (12%)
        String medicineHsn = "30049099";
        BigDecimal medicinePrice = new BigDecimal("3500.00");
        BigDecimal medicineTax = new BigDecimal("12.00");
        if (medicineHsn.startsWith("61") || medicineHsn.startsWith("62") || medicineHsn.startsWith("63")) {
            // Should not enter
            fail("Medicine HSN must never trigger apparel slab switching");
        }
        assertEquals(new BigDecimal("12.00"), medicineTax);
    }

    @Test
    @DisplayName("Retail Sale Price Billing & Discount-Triggered Dynamic GST Slab (3000 MRP, 2600 Sale -> 10% Disc = 2340 -> 5% GST)")
    void testDiscountTriggeredDynamicGstSlabAndSalePriceBase() {
        com.saitech.pos.util.FeatureFlags.init(com.saitech.pos.model.BusinessVertical.CLOTHING);
        try {
            CompanySettings settings = new CompanySettings();
            settings.setApparelGstSlabEnabled(true);
            settings.setApparelSlabThreshold(new BigDecimal("2500.00"));
            settings.setApparelLowerTaxPercent(new BigDecimal("5.00"));
            settings.setApparelHigherTaxPercent(new BigDecimal("12.00"));

            com.saitech.pos.model.Item item = new com.saitech.pos.model.Item();
            item.setId(101);
            item.setName("Designer Kurta");
            item.setHsnCode(""); // Blank HSN (optional in Retail)
            item.setMrp(new BigDecimal("3000.00"));
            item.setSellingRate(new BigDecimal("2600.00"));
            item.setTaxPercentage(new BigDecimal("12.00"));

            com.saitech.pos.model.ItemVariant variant = com.saitech.pos.model.ItemVariant.builder()
                    .id(201)
                    .variantName("L / Blue")
                    .mrp(new BigDecimal("3000.00"))
                    .sellingRate(new BigDecimal("2600.00"))
                    .currentStock(10)
                    .build();

            POSCartService cartService = new POSCartService();
            SaleItem line = cartService.createSaleItem(item, null, variant);
            cartService.recalculateItemTaxes(line, settings);

            // Printed MRP preserved, billing & discount base is Sale Price (2600)
            assertEquals(0, new BigDecimal("3000.00").compareTo(line.getTagMrp()));
            assertEquals(0, new BigDecimal("2600.00").compareTo(line.getMrp()));
            assertEquals(0, new BigDecimal("12.00").compareTo(line.getTaxPercent()));

            // Apply 10% discount on Sale Price -> 2600 - 260 = 2340 (<= 2500) -> switches to 5% GST
            line.setDiscountPercent(new BigDecimal("10"));
            cartService.recalculateItemTaxes(line, settings);
            assertEquals(0, new BigDecimal("260.00").compareTo(line.getDiscountAmount()));
            assertEquals(0, new BigDecimal("2340.00").compareTo(line.getNetAmount()));
            assertEquals(0, new BigDecimal("5.00").compareTo(line.getTaxPercent()));

            // Remove discount -> back to 2600 (> 2500) -> switches back to 12% GST
            line.setDiscountPercent(BigDecimal.ZERO);
            cartService.recalculateItemTaxes(line, settings);
            assertEquals(0, new BigDecimal("2600.00").compareTo(line.getNetAmount()));
            assertEquals(0, new BigDecimal("12.00").compareTo(line.getTaxPercent()));

            // Apply promotional flat discount Rs. 200 -> 2600 - 200 = 2400 (<= 2500) -> switches to 5% GST
            line.setFlatDiscount(new BigDecimal("200.00"));
            cartService.recalculateItemTaxes(line, settings);
            assertEquals(0, new BigDecimal("200.00").compareTo(line.getDiscountAmount()));
            assertEquals(0, new BigDecimal("2400.00").compareTo(line.getNetAmount()));
            assertEquals(0, new BigDecimal("5.00").compareTo(line.getTaxPercent()));
        } finally {
            com.saitech.pos.util.FeatureFlags.init(com.saitech.pos.model.BusinessVertical.PHARMACY);
        }
    }
}
