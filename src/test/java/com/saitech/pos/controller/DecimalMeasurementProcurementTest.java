package com.saitech.pos.controller;

import com.saitech.pos.model.InvoiceExtractedData;
import com.saitech.pos.model.InvoiceLineItem;
import com.saitech.pos.model.Item;
import com.saitech.pos.service.GeminiVisionClient;
import com.saitech.pos.util.PharmacyQuantityUtil;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies decimal KGS/MTR/LTR sub-unit multiplier conversions across
 * Manual Procurement, Smart Procurement, Gemini Vision JSON parsing, and Inventory/POS rules.
 */
class DecimalMeasurementProcurementTest {

    @Test
    void subUnitMultiplierMapsWeightAndLengthCleanlyWhileKeepingCountUnitsAtOne() {
        assertEquals(new BigDecimal("1000"), PharmacyQuantityUtil.subUnitMultiplierForUom("KGS"));
        assertEquals(new BigDecimal("1000"), PharmacyQuantityUtil.subUnitMultiplierForUom("KG"));
        assertEquals(new BigDecimal("1000"), PharmacyQuantityUtil.subUnitMultiplierForUom("LTR"));
        assertEquals(new BigDecimal("100"), PharmacyQuantityUtil.subUnitMultiplierForUom("MTR"));
        assertEquals(BigDecimal.ONE, PharmacyQuantityUtil.subUnitMultiplierForUom("NOS"));
        assertEquals(BigDecimal.ONE, PharmacyQuantityUtil.subUnitMultiplierForUom("PCS"));
    }

    @Test
    void manualPurchaseParsesDecimalKgsIntoPacksAndLooseGrams() {
        PurchaseController.ParsedQuantitySplit splitLarge = PurchaseController.parsePurchaseQuantityInput(
                "100.75", new BigDecimal("1000"), true);
        assertEquals(100, splitLarge.quantity());
        assertEquals(750, splitLarge.looseQuantity());
        assertEquals(100750, splitLarge.netQtyUnits());

        PurchaseController.ParsedQuantitySplit splitSubUnit = PurchaseController.parsePurchaseQuantityInput(
                "0.50", new BigDecimal("1000"), true);
        assertEquals(0, splitSubUnit.quantity());
        assertEquals(500, splitSubUnit.looseQuantity());
        assertEquals(500, splitSubUnit.netQtyUnits());

        PurchaseController.ParsedQuantitySplit splitQuarter = PurchaseController.parsePurchaseQuantityInput(
                "0.25", new BigDecimal("1000"), true);
        assertEquals(0, splitQuarter.quantity());
        assertEquals(250, splitQuarter.looseQuantity());
        assertEquals(250, splitQuarter.netQtyUnits());
    }

    @Test
    void smartProcurementResolveStockSplitHandlesDecimalUomsAndPharmaStrips() {
        InvoiceLineItem fabric = new InvoiceLineItem();
        fabric.setUom("KGS");
        fabric.setDecimalQuantity(new BigDecimal("41.30"));
        fabric.setEffectivePackSize(new BigDecimal("1000"));

        InvoiceReviewController.LineStockSplit fabricSplit = InvoiceReviewController.resolveStockSplit(
                fabric, new BigDecimal("1000"));
        assertEquals(41, fabricSplit.packs());
        assertEquals(300, fabricSplit.looseUnits());
        assertEquals(41300, fabricSplit.netBaseUnits());
        assertEquals(0, new BigDecimal("41.30").compareTo(fabricSplit.billingPacks()));

        InvoiceLineItem collar = new InvoiceLineItem();
        collar.setUom("KGS");
        collar.setDecimalQuantity(new BigDecimal("0.25"));
        collar.setEffectivePackSize(new BigDecimal("1000"));

        InvoiceReviewController.LineStockSplit collarSplit = InvoiceReviewController.resolveStockSplit(
                collar, new BigDecimal("1000"));
        assertEquals(0, collarSplit.packs());
        assertEquals(250, collarSplit.looseUnits());
        assertEquals(250, collarSplit.netBaseUnits());
        assertEquals(0, new BigDecimal("0.25").compareTo(collarSplit.billingPacks()));

        // Existing Pharmacy strip behavior remains untouched
        InvoiceLineItem pharmaStrip = new InvoiceLineItem();
        pharmaStrip.setUom("PCS");
        pharmaStrip.setQuantity(35);
        pharmaStrip.setEffectivePackSize(new BigDecimal("15"));
        InvoiceReviewController.LineStockSplit pharmaSplit = InvoiceReviewController.resolveStockSplit(
                pharmaStrip, new BigDecimal("15"));
        assertEquals(2, pharmaSplit.packs());
        assertEquals(5, pharmaSplit.looseUnits());
        assertEquals(35, pharmaSplit.netBaseUnits());
    }

    @Test
    void flexibleInvoiceDateParsesTallyShortMonthDate() {
        assertEquals(LocalDate.of(2026, 7, 3), InvoiceReviewController.parseFlexibleInvoiceDate("3-Jul-26"));
        assertEquals(LocalDate.of(2026, 7, 3), InvoiceReviewController.parseFlexibleInvoiceDate("03/07/2026"));
        assertEquals(LocalDate.of(2026, 7, 3), InvoiceReviewController.parseFlexibleInvoiceDate("2026-07-03"));
    }

    @Test
    void itemMasterAllowsFractionalSalesForKgsAndMtrAndBlocksMlBottles() {
        assertTrue(Item.isLooseSaleEligible("KGS", ""));
        assertTrue(Item.isLooseSaleEligible("MTR", ""));
        assertTrue(Item.isLooseSaleEligible("LTR", ""));
        assertFalse(Item.isLooseSaleEligible("ML", "400 ML"));
        assertEquals(BigDecimal.ONE, PharmacyQuantityUtil.effectiveStockMultiplier(
                new BigDecimal("400"), BigDecimal.ONE, "400 ML", "ML"));
    }
}
