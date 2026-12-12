package com.saitech.pos.model;

import com.saitech.pos.service.TaxCalculationService;
import com.saitech.pos.util.Capabilities;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.TenantContext;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class JewelleryVerticalReadinessTest {

    @BeforeEach
    void setTenant() {
        TenantContext.setCurrentTenantId(1);
    }

    @AfterEach
    void restoreVertical() {
        FeatureFlags.init(BusinessVertical.PHARMACY);
        TenantContext.clear();
    }

    @Test
    void testJewelleryVerticalEnablesRetailWholesaleVariantsChallanAndExchange() {
        FeatureFlags.init(BusinessVertical.JEWELLERY);

        assertTrue(FeatureFlags.isJewellery());
        assertTrue(FeatureFlags.isRetail());
        assertFalse(FeatureFlags.isPharmacy());

        assertTrue(Capabilities.supportsVariants());
        assertTrue(Capabilities.supportsPartyPricing(), "Wholesale party pricing must be enabled for jewellery");
        assertTrue(Capabilities.supportsDeliveryChallan(), "Approval/delivery challan must be enabled for jewellery");
        assertTrue(Capabilities.supportsExchangeWorkflow());
        assertTrue(Capabilities.supportsCustomerCreditLimit());
        assertFalse(Capabilities.requiresBatchTracking());
        assertFalse(Capabilities.requiresExpiryTracking());
    }

    @Test
    void testThreePercentGstForImitationJewelleryHsn7117() {
        TaxCalculationService taxService = new TaxCalculationService();

        // Intra-state 3% GST on Rs. 1030.00 inclusive MRP => Taxable 1000.00, CGST 15.00, SGST 15.00
        TaxCalculationService.TaxBreakdown intra = taxService.calculate(
                new BigDecimal("1030.00"), new BigDecimal("3.00"), false, true);
        assertEquals(0, new BigDecimal("1000.00").compareTo(intra.getTaxableValue()));
        assertEquals(0, new BigDecimal("15.00").compareTo(intra.getCgst()));
        assertEquals(0, new BigDecimal("15.00").compareTo(intra.getSgst()));
        assertEquals(0, BigDecimal.ZERO.compareTo(intra.getIgst()));

        // Inter-state 3% GST => IGST 30.00
        TaxCalculationService.TaxBreakdown inter = taxService.calculate(
                new BigDecimal("1030.00"), new BigDecimal("3.00"), true, true);
        assertEquals(0, new BigDecimal("1000.00").compareTo(inter.getTaxableValue()));
        assertEquals(0, new BigDecimal("30.00").compareTo(inter.getIgst()));
    }

    @Test
    void testCompactJewelleryBarcodeTagPdfGeneration(@TempDir Path tempDir) throws Exception {
        Item item = new Item();
        item.setName("Oxidised Jhumka");
        item.setBarcode("JW-OX-104");
        item.setStyleCode("OX-JH-104");
        item.setMaterial("Brass / Oxidised Silver");
        item.setImagePath("/images/ox_jh_104.jpg");
        assertEquals("/images/ox_jh_104.jpg", item.getImagePath());

        PrinterUtil.BulkPrintItem printItem = new PrinterUtil.BulkPrintItem(
                item, "JW-OX-104", "Oxidised Jhumka", "Rs.299.00", null, null, "Oxidised", 1);

        File ratTailPdf = tempDir.resolve("rat_tail.pdf").toFile();
        PrinterUtil.generateBarcodeLabelsPdf(printItem, "Jewellery Rat-Tail (38mm x 15mm)", ratTailPdf);
        assertTrue(ratTailPdf.exists() && ratTailPdf.length() > 0);
        try (PDDocument doc = PDDocument.load(ratTailPdf)) {
            assertEquals(1, doc.getNumberOfPages());
            PDRectangle box = doc.getPage(0).getMediaBox();
            assertEquals(107.71f, box.getWidth(), 0.5f);
            assertEquals(42.52f, box.getHeight(), 0.5f);
        }

        File miniTagPdf = tempDir.resolve("mini_tag.pdf").toFile();
        PrinterUtil.generateBarcodeLabelsPdf(printItem, "Jewellery Tag (25mm x 15mm)", miniTagPdf);
        assertTrue(miniTagPdf.exists() && miniTagPdf.length() > 0);
        try (PDDocument doc = PDDocument.load(miniTagPdf)) {
            assertEquals(1, doc.getNumberOfPages());
            PDRectangle box = doc.getPage(0).getMediaBox();
            assertEquals(70.87f, box.getWidth(), 0.5f);
            assertEquals(42.52f, box.getHeight(), 0.5f);
        }
    }
}
