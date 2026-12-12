package com.saitech.pos.controller;

import com.saitech.pos.model.BusinessVertical;
import com.saitech.pos.model.Category;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.model.InvoiceLineItem;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.Shortage;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.print.PurchaseInvoicePrintLayout;
import com.saitech.pos.util.print.PurchaseOrderPrintLayout;
import com.saitech.pos.util.print.TransactionPrintDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class PurchaseRetailAlignmentTest {

    @AfterEach
    void restorePharmacyDefault() {
        FeatureFlags.init(BusinessVertical.PHARMACY);
    }

    @Test
    void testResolveDefaultExGstCostRate_PharmacyVsRetail() {
        Item item = new Item();
        item.setMrp(new BigDecimal("1120.00"));
        item.setPurchaseRate(BigDecimal.ZERO);

        BigDecimal taxMultiplier = new BigDecimal("1.12");

        // Pharmacy keeps statutory 20% margin PTR estimation
        BigDecimal pharmacyCost = PurchaseController.resolveDefaultExGstCostRate(item, taxMultiplier, true);
        assertEquals(new BigDecimal("800.00"), pharmacyCost);

        // Retail clothing must NOT auto-fabricate a 20% pharma margin
        BigDecimal retailCost = PurchaseController.resolveDefaultExGstCostRate(item, taxMultiplier, false);
        assertEquals(BigDecimal.ZERO, retailCost);

        // When item already has a purchaseRate, both verticals use it
        item.setPurchaseRate(new BigDecimal("650.00"));
        assertEquals(new BigDecimal("650.00"), PurchaseController.resolveDefaultExGstCostRate(item, taxMultiplier, false));
        assertEquals(new BigDecimal("650.00"), PurchaseController.resolveDefaultExGstCostRate(item, taxMultiplier, true));
    }

    @Test
    void testVariantSizeRunRow_PurchaseModeShowsCostOrMrp() {
        ItemVariant variant = ItemVariant.builder()
                .variantName("L / Blue")
                .size("L")
                .color("Blue")
                .sku("TSH-L-BLU")
                .mrp(new BigDecimal("999.00"))
                .sellingRate(new BigDecimal("899.00"))
                .purchaseRate(new BigDecimal("520.00"))
                .currentStock(10)
                .build();

        VariantSelectorController.SizeRunRow posRow = new VariantSelectorController.SizeRunRow(variant, false);
        assertEquals("₹ 899.00", posRow.getRate());

        VariantSelectorController.SizeRunRow purchaseRow = new VariantSelectorController.SizeRunRow(variant, true);
        assertEquals("520.00", purchaseRow.getRate());
        assertEquals("999.00", purchaseRow.getMrpText());

        purchaseRow.setPurchaseRate(new BigDecimal("540.00"));
        purchaseRow.setMrp(new BigDecimal("1049.00"));
        assertEquals(new BigDecimal("540.00"), purchaseRow.getPurchaseRate());
        assertEquals(new BigDecimal("1049.00"), purchaseRow.getMrp());

        variant.setPurchaseRate(BigDecimal.ZERO);
        VariantSelectorController.SizeRunRow purchaseFallbackRow = new VariantSelectorController.SizeRunRow(variant, true, new BigDecimal("480.00"), new BigDecimal("999.00"));
        assertEquals("480.00", purchaseFallbackRow.getRate());
        assertEquals("999.00", purchaseFallbackRow.getMrpText());
    }

    @Test
    void testSmartScanAutoCreateKeepsSameNameDifferentBarcodesSeparate() {
        InvoiceLineItem first = new InvoiceLineItem();
        first.setItemName("Cotton Shirt");
        first.setBarcode("890000000001");
        InvoiceLineItem second = new InvoiceLineItem();
        second.setItemName("Cotton Shirt");
        second.setBarcode("890000000002");

        assertNotEquals(InvoiceReviewController.autoCreateIdentityKey(first),
                InvoiceReviewController.autoCreateIdentityKey(second));
        assertFalse(InvoiceReviewController.sameAutoCreateIdentity(first, second));
    }

    @Test
    void smartScanAutoCreateUsesPharmacyParentCategoryAndNeverGuessesOne() {
        Category subCategory = new Category(2, "Drops and Ointments", 1, "Allopathic", null, null);
        Category parentCategory = new Category(1, "Allopathic", null, null, null, null);

        assertSame(parentCategory, InvoiceReviewController.resolveDefaultAutoCreateCategory(
                List.of(subCategory, parentCategory), true));
        assertNull(InvoiceReviewController.resolveDefaultAutoCreateCategory(List.of(subCategory), true));
    }

    @Test
    void smartScanAutoCreatePreservesExtractedSalt() {
        InvoiceLineItem line = new InvoiceLineItem();
        line.setItemName("Vertin 16 Tablet");
        line.setGenericName("Betahistine Dihydrochloride 16 mg");

        Item item = InvoiceReviewController.buildAutoCreatedItemFromLine(line, true);

        assertEquals("Betahistine Dihydrochloride 16 mg", item.getGenericName());
    }

    @Test
    void smartScanKeepsExtractedSaltWhenMatchedMasterIsBlank() {
        InvoiceLineItem line = new InvoiceLineItem();
        line.setItemName("Vertin 16 Tablet");
        line.setGenericName("Betahistine Dihydrochloride 16 mg");

        Item matched = new Item();
        matched.setGenericName("");

        assertEquals(line.getGenericName(), InvoiceReviewController.resolveEffectiveGenericName(
                line.getGenericName(), matched.getGenericName()));
    }

    @Test
    void smartScanCommitPreflightRequiresRatesAndPharmacyMasterFieldsOnlyForNewMedicine() {
        InvoiceLineItem retail = new InvoiceLineItem();
        retail.setItemName("Cotton Fabric");
        retail.setMatchedItemId(42);
        retail.setQuantity(2);
        retail.setPurchaseRate(new BigDecimal("120.00"));
        assertTrue(InvoiceReviewController.smartScanCommitErrors(retail, false).isEmpty());

        InvoiceLineItem pharmacy = new InvoiceLineItem();
        pharmacy.setItemName("New Medicine");
        pharmacy.setQuantity(1);
        pharmacy.setPurchaseRate(new BigDecimal("10.00"));
        assertTrue(InvoiceReviewController.smartScanCommitErrors(pharmacy, true).stream()
                .anyMatch(error -> error.contains("Positive MRP")));
        assertTrue(InvoiceReviewController.smartScanCommitErrors(pharmacy, true).stream()
                .anyMatch(error -> error.contains("Manufacturer")));
    }

    @Test
    void testPurchaseInvoicePrintLayout_RetailVsPharmacy() {
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setInvoiceNo("PUR-2526/0001");
        invoice.setInvoiceDate(LocalDate.of(2026, 11, 27));
        invoice.setVendorName("Raymond Apparel");
        invoice.setTotalAmount(new BigDecimal("1000.00"));
        invoice.setDiscountAmount(BigDecimal.ZERO);
        invoice.setTaxAmount(new BigDecimal("50.00"));
        invoice.setRoundOff(BigDecimal.ZERO);
        invoice.setNetAmount(new BigDecimal("1050.00"));

        PurchaseItem item = new PurchaseItem();
        item.setItemName("Cotton Shirt [L / White]");
        item.setGenericName("100% Cotton");
        item.setBatchNo("CS-L-WHT");
        item.setQuantity(2);
        item.setPurchaseRate(new BigDecimal("500.00"));
        item.setMrp(new BigDecimal("999.00"));
        item.setTaxPercent(new BigDecimal("5"));
        item.setTaxAmount(new BigDecimal("50.00"));
        item.setNetAmount(new BigDecimal("1050.00"));
        invoice.setItems(List.of(item));

        FeatureFlags.init(BusinessVertical.CLOTHING);
        TransactionPrintDocument retailDoc = PurchaseInvoicePrintLayout.document(invoice, null);
        assertEquals("Item / Variant Details", retailDoc.columns().get(0).title());
        assertEquals("SKU / Batch", retailDoc.columns().get(1).title());
        assertTrue(retailDoc.rows().get(0).get(0).contains("Spec: 100% Cotton"));
        assertEquals("CS-L-WHT", retailDoc.rows().get(0).get(1));
        assertFalse(retailDoc.rows().get(0).get(1).contains("Exp:"));

        FeatureFlags.init(BusinessVertical.PHARMACY);
        TransactionPrintDocument pharmaDoc = PurchaseInvoicePrintLayout.document(invoice, null);
        assertEquals("Medicine / Details", pharmaDoc.columns().get(0).title());
        assertEquals("Batch / Exp", pharmaDoc.columns().get(1).title());
        assertTrue(pharmaDoc.rows().get(0).get(0).contains("Generic: 100% Cotton"));
        assertTrue(pharmaDoc.rows().get(0).get(1).contains("Exp: -"));
    }

    @Test
    void testPurchaseOrderPrintLayout_RetailVsPharmacy() {
        Shortage s = new Shortage();
        s.setItemName("Denim Jeans");
        s.setRequestedQty(10);
        s.setFulfilledQty(0);

        FeatureFlags.init(BusinessVertical.CLOTHING);
        TransactionPrintDocument retailPo = PurchaseOrderPrintLayout.document("PO-1", List.of(s), null, "Admin", null);
        assertTrue(retailPo.noteLines().get(0).contains("with the store."));

        FeatureFlags.init(BusinessVertical.PHARMACY);
        TransactionPrintDocument pharmaPo = PurchaseOrderPrintLayout.document("PO-1", List.of(s), null, "Admin", null);
        assertTrue(pharmaPo.noteLines().get(0).contains("with the pharmacy."));
    }

    @Test
    void testParentVsVariantPricingAndInventoryRange() {
        FeatureFlags.init(BusinessVertical.CLOTHING);
        Item parent = new Item();
        parent.setMrp(new BigDecimal("350.00"));
        parent.setSellingRate(new BigDecimal("350.00"));

        ItemVariant var300 = ItemVariant.builder()
                .mrp(new BigDecimal("350.00"))
                .sellingRate(new BigDecimal("300.00"))
                .build();
        ItemVariant var350 = ItemVariant.builder()
                .mrp(new BigDecimal("350.00"))
                .sellingRate(new BigDecimal("350.00"))
                .build();

        assertEquals(new BigDecimal("300.00"), POSController.resolveEffectiveBillingRate(parent, var300, null, false));
        assertEquals(new BigDecimal("350.00"), POSController.resolveEffectiveBillingRate(parent, var350, null, false));
        assertEquals(new BigDecimal("350.00"), POSController.resolveTagMrp(parent, var300, null));

        assertEquals("300.00 - 350.00",
                InventoryController.formatPriceOrRange(new BigDecimal("350.00"), new BigDecimal("300.00"), new BigDecimal("350.00")));
        assertEquals("350.00",
                InventoryController.formatPriceOrRange(new BigDecimal("350.00"), new BigDecimal("350.00"), new BigDecimal("350.00")));
        assertEquals("",
                InventoryController.formatPriceOrRange(BigDecimal.ZERO, null, null));
    }

    @Test
    void testSmartAndManualProcurementDoNotCopyPurchaseRateIntoRetailPrices() {
        com.saitech.pos.model.InvoiceLineItem b2bLine = new com.saitech.pos.model.InvoiceLineItem();
        b2bLine.setItemName("COLOUR FABRICS - 27\" L/D BLACK");
        b2bLine.setPurchaseRate(new BigDecimal("265.00"));
        b2bLine.setMrp(BigDecimal.ZERO);

        Item retailCreated = InvoiceReviewController.buildAutoCreatedItemFromLine(b2bLine, false);
        assertEquals(new BigDecimal("265.00"), retailCreated.getPurchaseRate());
        assertEquals(BigDecimal.ZERO, retailCreated.getMrp());
        assertEquals(BigDecimal.ZERO, retailCreated.getSellingRate());
        assertEquals(BigDecimal.ZERO, retailCreated.getWholesaleRate());
        assertEquals(BigDecimal.ZERO, InvoiceReviewController.resolveCommitMrp(b2bLine, new BigDecimal("265.00"), false));

        // Optional explicit prices entered in Smart Review are respected without inventing MRP
        b2bLine.setSellingRate(new BigDecimal("399.00"));
        b2bLine.setWholesaleRate(new BigDecimal("340.00"));
        Item retailPriced = InvoiceReviewController.buildAutoCreatedItemFromLine(b2bLine, false);
        assertEquals(new BigDecimal("265.00"), retailPriced.getPurchaseRate());
        assertEquals(BigDecimal.ZERO, retailPriced.getMrp());
        assertEquals(new BigDecimal("399.00"), retailPriced.getSellingRate());
        assertEquals(new BigDecimal("340.00"), retailPriced.getWholesaleRate());

        // Pharmacy behavior untouched
        com.saitech.pos.model.InvoiceLineItem pharmaLine = new com.saitech.pos.model.InvoiceLineItem();
        pharmaLine.setItemName("DOLO 650");
        pharmaLine.setBarcode("8901234567890");
        pharmaLine.setGenericName("PARACETAMOL");
        pharmaLine.setBrandName("DOLO");
        pharmaLine.setManufacturerName("MICRO LABS");
        pharmaLine.setNetContent("15 TABLETS");
        pharmaLine.setDrugScheduleName("H");
        pharmaLine.setPrescriptionRequired(true);
        pharmaLine.setPurchaseRate(new BigDecimal("24.00"));
        Item pharmaCreated = InvoiceReviewController.buildAutoCreatedItemFromLine(pharmaLine, true);
        assertEquals("8901234567890", pharmaCreated.getBarcode());
        assertEquals("PARACETAMOL", pharmaCreated.getGenericName());
        assertEquals("DOLO", pharmaCreated.getBrandName());
        assertEquals("MICRO LABS", pharmaCreated.getManufacturerName());
        assertEquals("15 TABLETS", pharmaCreated.getNetContent());
        assertEquals("H", pharmaCreated.getDrugScheduleName());
        assertTrue(pharmaCreated.isPrescriptionRequired());
        assertEquals(BigDecimal.ZERO, pharmaCreated.getMrp());
        assertEquals(BigDecimal.ZERO, pharmaCreated.getSellingRate());

        // Manual procurement helper
        assertEquals(BigDecimal.ZERO, PurchaseController.resolveDefaultLineMrp(BigDecimal.ZERO, new BigDecimal("265.00"), false));
        assertEquals(new BigDecimal("24.00"), PurchaseController.resolveDefaultLineMrp(BigDecimal.ZERO, new BigDecimal("24.00"), true));
    }

    @Test
    void testPosBlocksUnpricedRetailItemWithClearActionableMessage() {
        assertTrue(POSController.isUnpricedSaleBlocked(BigDecimal.ZERO, false));
        assertTrue(POSController.isUnpricedSaleBlocked(null, false));
        assertFalse(POSController.isUnpricedSaleBlocked(new BigDecimal("399.00"), false));
        assertFalse(POSController.isUnpricedSaleBlocked(BigDecimal.ZERO, true));

        Item unpriced = new Item();
        unpriced.setName("COLOUR FABRICS - 27\" L/D BLACK");
        unpriced.setPurchaseRate(new BigDecimal("265.00"));
        unpriced.setMrp(BigDecimal.ZERO);
        unpriced.setSellingRate(BigDecimal.ZERO);

        FeatureFlags.init(BusinessVertical.CLOTHING);
        BigDecimal resolved = POSController.resolveEffectiveBillingRate(unpriced, null, null, false);
        assertEquals(BigDecimal.ZERO, resolved);
        assertTrue(POSController.isUnpricedSaleBlocked(resolved, false));

        String msg = POSController.buildUnpricedItemBlockMessage(unpriced, null, false);
        assertTrue(msg.contains("Inventory Management"));
        assertTrue(msg.contains("Needs Pricing"));
        assertTrue(msg.contains("Edit"));
        assertTrue(msg.contains("Sale Price"));
    }

    @Test
    void testBarcodeLabelAndBulkRowResolutionHandleZeroMrpRetailItems() {
        FeatureFlags.init(BusinessVertical.CLOTHING);

        // Retail item priced via Sale Price only (MRP = 0)
        assertEquals("Price: Rs.399.00",
                BarcodePrintDialogController.formatBarcodePriceLabel(BigDecimal.ZERO, new BigDecimal("399.00")));
        // Dual MRP + discounted Sale Price
        assertEquals("MRP:499 Sale:399",
                BarcodePrintDialogController.formatBarcodePriceLabel(new BigDecimal("499.00"), new BigDecimal("399.00")));
        // Unpriced item omits price string
        assertEquals("",
                BarcodePrintDialogController.formatBarcodePriceLabel(BigDecimal.ZERO, BigDecimal.ZERO));

        Item nonVariantPriced = new Item();
        nonVariantPriced.setName("COTTON SHIRT");
        nonVariantPriced.setPurchaseRate(new BigDecimal("265.00"));
        nonVariantPriced.setMrp(BigDecimal.ZERO);
        nonVariantPriced.setSellingRate(new BigDecimal("399.00"));

        BulkBarcodePrintDialogController.PrintRow row =
                new BulkBarcodePrintDialogController.PrintRow(nonVariantPriced, 10, 1);
        assertEquals(BigDecimal.ZERO, BulkBarcodePrintDialogController.resolveRowTagMrp(row));
        assertEquals(new BigDecimal("399.00"), BulkBarcodePrintDialogController.resolveRowSalePrice(row));

        // Pharmacy keeps MRP prefix
        FeatureFlags.init(BusinessVertical.PHARMACY);
        assertEquals("MRP: Rs.24.00",
                BarcodePrintDialogController.formatBarcodePriceLabel(new BigDecimal("24.00"), BigDecimal.ZERO));
        FeatureFlags.init(BusinessVertical.CLOTHING);
    }

    @Test
    void testSaleExchangeRateResolutionBlocksUnpricedAndFallsBackToMrp() {
        FeatureFlags.init(BusinessVertical.CLOTHING);

        Item unpriced = new Item();
        unpriced.setName("UNPRICED KURTA");
        unpriced.setPurchaseRate(new BigDecimal("265.00"));
        unpriced.setMrp(BigDecimal.ZERO);
        unpriced.setSellingRate(BigDecimal.ZERO);

        BigDecimal unpricedRate = SaleExchangeController.resolveEffectiveRate(unpriced, null, false);
        assertEquals(BigDecimal.ZERO, unpricedRate);
        assertTrue(POSController.isUnpricedSaleBlocked(unpricedRate, false));

        Item mrpOnly = new Item();
        mrpOnly.setName("BRANDED SHIRT");
        mrpOnly.setMrp(new BigDecimal("999.00"));
        mrpOnly.setSellingRate(BigDecimal.ZERO);

        BigDecimal mrpFallback = SaleExchangeController.resolveEffectiveRate(mrpOnly, null, false);
        assertEquals(new BigDecimal("999.00"), mrpFallback);
        assertFalse(POSController.isUnpricedSaleBlocked(mrpFallback, false));
    }

    @Test
    void exchangePreservesRetailBillingAndChannelSnapshots() {
        SaleInvoice original = new SaleInvoice();
        original.setBillingMode("SMART");
        original.setSalesChannel("WHOLESALE");
        SaleItem issued = new SaleItem();
        issued.setItemName("Cotton Shirt");
        issued.setQuantity(1);
        issued.setMrp(new BigDecimal("750.00"));
        issued.setNetAmount(new BigDecimal("750.00"));

        SaleInvoice exchanged = SaleExchangeController.buildExchangeNewInvoice(original, List.of(issued));

        assertEquals("SMART", exchanged.getBillingMode());
        assertEquals("WHOLESALE", exchanged.getSalesChannel());
    }

    @Test
    void testPosBillingRateColumnHeaderReflectsRetailWholesaleAndPharmacyModes() {
        assertEquals("MRP", POSController.resolveBillingRateColumnTitle(true, false));
        assertEquals("MRP", POSController.resolveBillingRateColumnTitle(true, true));
        assertEquals("Sale Price", POSController.resolveBillingRateColumnTitle(false, false));
        assertEquals("Wholesale Price", POSController.resolveBillingRateColumnTitle(false, true));
    }
}
