package com.saitech.pos.controller;

import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.util.PrinterUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VariantBarcodePrintTest {

    @BeforeEach
    void setUp() {
        com.saitech.pos.util.TenantContext.setCurrentTenantId(1);
    }

    @AfterEach
    void tearDown() {
        com.saitech.pos.util.TenantContext.clear();
    }

    @Test
    void testVariantPrintRowMapping() {
        Item item = new Item();
        item.setId(101);
        item.setName("Men's Slim Fit Denim Jeans");
        item.setBarcode("890123456789");
        item.setMrp(new BigDecimal("1999.00"));

        ItemVariant variant = ItemVariant.builder()
                .id(501)
                .itemId(101)
                .color("Dark Navy")
                .size("32")
                .sku("JNS-NVY-32")
                .barcode("890123456701")
                .mrp(new BigDecimal("2199.00"))
                .sellingRate(new BigDecimal("2099.00"))
                .currentStock(15)
                .build();

        BulkBarcodePrintDialogController.PrintRow row =
                new BulkBarcodePrintDialogController.PrintRow(item, variant, variant.getCurrentStock(), 15);

        assertEquals("Men's Slim Fit Denim Jeans [32 / Dark Navy]", row.getName());
        assertEquals("890123456701", row.getBarcode());
        assertEquals(15, row.getStock());
        assertEquals(15, row.getCopies());
        assertNotNull(row.getVariant());
    }

    @Test
    void testGenerateVariantBarcodeLabelPdf() throws Exception {
        Item item = new Item();
        item.setId(102);
        item.setName("Women's Floral Summer Dress");
        item.setBarcode("890987654321");

        ItemVariant v1 = ItemVariant.builder()
                .id(601)
                .itemId(102)
                .color("Blush Pink")
                .size("M")
                .barcode("890987654301")
                .mrp(new BigDecimal("1499.00"))
                .currentStock(8)
                .build();

        ItemVariant v2 = ItemVariant.builder()
                .id(602)
                .itemId(102)
                .color("Blush Pink")
                .size("L")
                .barcode("890987654302")
                .mrp(new BigDecimal("1499.00"))
                .currentStock(12)
                .build();

        PrinterUtil.BulkPrintItem item1 = new PrinterUtil.BulkPrintItem(
                item, v1.getBarcode(), item.getName() + " [M / Blush Pink]", "1499.00",
                "", "", "Size: M | Color: Blush Pink", 2);

        PrinterUtil.BulkPrintItem item2 = new PrinterUtil.BulkPrintItem(
                item, v2.getBarcode(), item.getName() + " [L / Blush Pink]", "1499.00",
                "", "", "Size: L | Color: Blush Pink", 2);

        File tempPdf = File.createTempFile("variant_barcode_test_", ".pdf");
        tempPdf.deleteOnExit();

        PrinterUtil.generateLabelSizePdf(List.of(item1, item2), "50mm x 25mm", tempPdf);

        assertTrue(tempPdf.exists(), "PDF should exist");
        assertTrue(tempPdf.length() > 0, "PDF should not be empty");
    }
}
