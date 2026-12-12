package com.saitech.pos.util;

import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.BusinessVertical;
import com.saitech.pos.util.print.SaleInvoicePrintLayout;
import com.saitech.pos.util.print.TransactionPrintDocument;
import javafx.scene.Node;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

public class PrinterUtilTest {
    
    @BeforeAll
    public static void setup() {
        JavaFxTestBootstrap.initToolkit();
        com.saitech.pos.util.TenantContext.setCurrentTenantId(1);
    }

    @Test
    public void testCreateInvoiceContent() {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceNo("TEST-001");
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setTotalAmount(new BigDecimal("100.00"));
        invoice.setNetAmount(new BigDecimal("100.00"));
        invoice.setTaxAmount(BigDecimal.ZERO);
        invoice.setDiscountAmount(BigDecimal.ZERO);
        
        SaleItem item = new SaleItem();
        item.setItemName("Test Item");
        item.setQuantity(1);
        item.setMrp(new BigDecimal("100.00"));
        item.setNetAmount(new BigDecimal("100.00"));
        invoice.setItems(Collections.singletonList(item));

        Node node = PrinterUtil.createInvoiceContent(invoice);
        assertNotNull(node);
    }

    @Test
    public void testRetailSmartAndNormalInvoiceLayoutsAreDistinct() {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceNo("RET-001");
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setSalesChannel("WHOLESALE");
        SaleItem item = new SaleItem();
        item.setItemName("Cotton Shirt [L / Blue]");
        item.setSku("TSH-L-BLU-SKU");
        item.setBatchNo("TSH-L-BLU");
        item.setQuantity(2);
        item.setUnitRatio(BigDecimal.ONE);
        item.setMrp(new BigDecimal("750.00"));
        item.setNetAmount(new BigDecimal("1500.00"));
        invoice.setItems(List.of(item));

        FeatureFlags.init(BusinessVertical.CLOTHING);
        invoice.setBillingMode("SMART");
        TransactionPrintDocument smart = SaleInvoicePrintLayout.document(invoice, null);
        assertEquals("Retail Smart Invoice", smart.title());
        assertEquals("SKU", smart.columns().get(2).title());
        assertEquals("Wholesale Rate", smart.columns().get(4).title());
        assertEquals("TSH-L-BLU-SKU", smart.rows().get(0).get(2));

        invoice.setBillingMode("NORMAL");
        TransactionPrintDocument normal = SaleInvoicePrintLayout.document(invoice, null);
        assertEquals("Retail Invoice", normal.title());
        assertEquals("Wholesale Rate", normal.columns().get(5).title());
        assertNotEquals(smart.columns().size(), normal.columns().size());

        FeatureFlags.init(BusinessVertical.PHARMACY);
    }

    @Test
    public void testChoosePdfFileUsesTempFallbackInTestMode() throws Exception {
        String original = System.getProperty("pos.test.mode");
        System.setProperty("pos.test.mode", "true");
        try {
            java.lang.reflect.Method method = PrinterUtil.class.getDeclaredMethod("choosePdfFile", String.class);
            method.setAccessible(true);
            java.io.File file = (java.io.File) method.invoke(null, "Payment Receipt");
            assertNotNull(file);
            assertTrue(file.getName().startsWith("Payment_Receipt"));
            assertTrue(file.getName().endsWith(".pdf"));
        } finally {
            if (original == null) {
                System.clearProperty("pos.test.mode");
            } else {
                System.setProperty("pos.test.mode", original);
            }
        }
    }

    @Test
    public void testGenerateA4GridPdf() throws Exception {
        java.io.File tempFile = java.io.File.createTempFile("a4_test_labels_", ".pdf");
        tempFile.deleteOnExit();

        com.saitech.pos.model.Item item = new com.saitech.pos.model.Item();
        item.setName("Thyronorm 125mcg");
        item.setBarcode("890123456789");
        item.setMrp(new BigDecimal("150.00"));

        PrinterUtil.BulkPrintItem bulkItem = new PrinterUtil.BulkPrintItem(
            item, "890123456789", "Thyronorm 125mcg", "150.00", "B1234", "12/28", "", 5
        );

        PrinterUtil.generateA4GridPdf(java.util.List.of(bulkItem), "A4 Sheet (3x10 Grid - 30 Labels)", tempFile);

        assertTrue(tempFile.exists());
        assertTrue(tempFile.length() > 0);
    }

    @Test
    public void testCreditNoteQuantityIsStrictlyNumerical() {
        com.saitech.pos.model.SaleReturn sr = new com.saitech.pos.model.SaleReturn();
        sr.setReturnNo("CR-TEST-001");
        sr.setReturnDate(java.time.LocalDateTime.now());
        sr.setTotalAmount(new BigDecimal("150.00"));
        sr.setNetAmount(new BigDecimal("150.00"));

        com.saitech.pos.model.SaleReturnItem item = new com.saitech.pos.model.SaleReturnItem();
        item.setItemName("Nocold Tablet");
        item.setQuantity(15);
        item.setLooseQuantity(0);
        item.setUnitRatio(BigDecimal.ONE);
        item.setMrp(new BigDecimal("10.00"));
        item.setPrice(new BigDecimal("10.00"));
        item.setNetAmount(new BigDecimal("150.00"));
        sr.setItems(Collections.singletonList(item));

        com.saitech.pos.util.print.TransactionPrintDocument doc =
                com.saitech.pos.util.print.SaleCreditNotePrintLayout.document(sr, "Test Customer", null);

        assertNotNull(doc);
        assertFalse(doc.rows().isEmpty());
        List<String> firstRow = doc.rows().get(0);
        // Column 7 is "QTY."
        assertEquals("QTY.", doc.columns().get(7).title());
        assertEquals("15", firstRow.get(7), "Credit note quantity should be numerical only, without 'pcs' suffix");
    }

    @Test
    public void testGenerateInvoicePdfTempFileIsA4Portrait() throws Exception {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceNo("INV-TEST-002");
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setTotalAmount(new BigDecimal("100.00"));
        invoice.setNetAmount(new BigDecimal("100.00"));
        invoice.setTaxAmount(BigDecimal.ZERO);
        invoice.setDiscountAmount(BigDecimal.ZERO);

        SaleItem item = new SaleItem();
        item.setItemName("Paracetamol 650");
        item.setQuantity(10);
        item.setUnitRatio(BigDecimal.ONE);
        item.setMrp(new BigDecimal("20.00"));
        item.setNetAmount(new BigDecimal("100.00"));
        invoice.setItems(Collections.singletonList(item));

        java.io.File pdfFile = PrinterUtil.generateInvoicePdfTempFile(invoice);
        assertNotNull(pdfFile);
        assertTrue(pdfFile.exists());
        assertTrue(pdfFile.length() > 0);

        try (org.apache.pdfbox.pdmodel.PDDocument doc = org.apache.pdfbox.pdmodel.PDDocument.load(pdfFile)) {
            assertEquals(1, doc.getNumberOfPages());
            org.apache.pdfbox.pdmodel.common.PDRectangle mediaBox = doc.getPage(0).getMediaBox();
            assertEquals(org.apache.pdfbox.pdmodel.common.PDRectangle.A4.getWidth(), mediaBox.getWidth(), 0.1f);
            assertEquals(org.apache.pdfbox.pdmodel.common.PDRectangle.A4.getHeight(), mediaBox.getHeight(), 0.1f);
        } finally {
            pdfFile.delete();
        }
    }

    @Test
    public void testToCrispPrintImageDarkensTextAndPreservesWhiteBackground() {
        java.awt.image.BufferedImage argb = new java.awt.image.BufferedImage(
                4, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        argb.setRGB(0, 0, 0xFFFFFFFF); // Pure white background
        argb.setRGB(1, 0, 0xFFF3F3F3); // Soft table header tint preserved
        argb.setRGB(2, 0, 0xFF111111); // Former muted black snapped to pure #000000
        argb.setRGB(3, 0, 0xFF787878); // Anti-aliased gray stem snapped to pure #000000

        java.awt.image.BufferedImage crisp = PrinterUtil.toCrispPrintImage(argb);
        assertNotNull(crisp);
        assertEquals(java.awt.image.BufferedImage.TYPE_INT_RGB, crisp.getType());
        assertEquals(0xFFFFFF, crisp.getRGB(0, 0) & 0xFFFFFF);
        assertEquals(0xF3F3F3, crisp.getRGB(1, 0) & 0xFFFFFF);
        assertEquals(0x000000, crisp.getRGB(2, 0) & 0xFFFFFF);
        assertEquals(0x000000, crisp.getRGB(3, 0) & 0xFFFFFF);
    }
}
