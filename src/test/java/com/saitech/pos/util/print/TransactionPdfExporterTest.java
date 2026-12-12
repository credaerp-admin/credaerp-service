package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransactionPdfExporterTest {

    @Test
    void exportCreatesSearchableInvoicePdfWithFullMedicineText() throws Exception {
        SaleItem item = new SaleItem();
        item.setItemName("AMOXYCILLIN AND POTASSIUM CLAVULANATE ORAL SUSPENSION 457 MG EXTENDED RELIEF");
        item.setGenericName("AMOXYCILLIN + CLAVULANATE");
        item.setHsnCode("30049069");
        item.setBatchNo("BATCH-ALPHA-2026");
        item.setExpiryDate(LocalDate.of(2027, 6, 1));
        item.setQuantity(3);
        item.setLooseQuantity(2);
        item.setFreeQuantity(1);
        item.setMrp(new BigDecimal("185.00"));
        item.setItemPrice(new BigDecimal("158.50"));
        item.setTaxPercent(new BigDecimal("12"));
        item.setDiscountAmount(new BigDecimal("5.25"));
        item.setDiscountPercent(new BigDecimal("3.2"));
        item.setNetAmount(new BigDecimal("177.27"));

        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceNo("INV-9001");
        invoice.setInvoiceDate(LocalDateTime.of(2026, 3, 28, 14, 40));
        invoice.setCustomerName("Amit Sharma");
        invoice.setCustomerPhone("9876543210");
        invoice.setDoctorName("Dr. Rao");
        invoice.setPaymentMode("Cash");
        invoice.setPaymentStatus("Paid");
        invoice.setCreatedByUsername("cashier_1");
        invoice.setTotalAmount(new BigDecimal("185.00"));
        invoice.setDiscountAmount(new BigDecimal("5.25"));
        invoice.setTaxableAmount(new BigDecimal("158.50"));
        invoice.setTaxAmount(new BigDecimal("18.77"));
        invoice.setNetAmount(new BigDecimal("177.27"));
        invoice.setPaidAmount(new BigDecimal("177.27"));
        invoice.setBalanceAmount(BigDecimal.ZERO);
        invoice.setItems(List.of(item));

        CompanySettings settings = new CompanySettings();
        settings.setPharmacyName("CredaERP Pharmacy");
        settings.setAddress("12 Health Street, Kolkata");
        settings.setPhone("9876543210");
        settings.setEmail("care@arogyapos.in");
        settings.setFooterMessage("Take medicines as advised.");

        Path output = Files.createTempFile("transaction-export-", ".pdf");
        try {
            TransactionPrintDocument document = SaleInvoicePrintLayout.document(invoice, settings);
            TransactionPdfExporter.export(document, settings, output.toFile());

            assertTrue(Files.size(output) > 0, "PDF should be created");

            try (PDDocument pdf = PDDocument.load(output.toFile())) {
                String text = new PDFTextStripper().getText(pdf);
                assertTrue(text.contains("INV-9001"));
                assertTrue(text.contains("Amit Sharma"));
                assertTrue(text.contains("30049069"));
                assertTrue(text.contains("AMOXYCILLIN AND POTASSIUM"));
                assertTrue(text.contains("CLAVULANATE ORAL SUSPENSION"));
                assertTrue(text.contains("457 MG EXTENDED RELIEF"));
                assertTrue(text.contains("BATCH-ALPHA"));
                assertTrue(text.contains("-2026"));
                // When customer has no GSTIN, GSTIN field should NOT appear
                assertFalse(text.contains("Customer GSTIN"));
                assertFalse(text.contains("GSTIN: -"));
            }
        } finally {
            Files.deleteIfExists(output);
        }
    }

    @Test
    void exportIncludesCustomerGstinWhenPresent() throws Exception {
        SaleItem item = new SaleItem();
        item.setItemName("Classic Formal Shirt");
        item.setHsnCode("620520");
        item.setQuantity(2);
        item.setMrp(new BigDecimal("1500.00"));
        item.setItemPrice(new BigDecimal("1500.00"));
        item.setNetAmount(new BigDecimal("3000.00"));

        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceNo("INV-9002");
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setCustomerName("Rajesh Garments B2B");
        invoice.setCustomerPhone("9820012345");
        invoice.setCustomerGstin("27AAACF8912C1ZN");
        invoice.setItems(List.of(item));

        CompanySettings settings = new CompanySettings();
        settings.setPharmacyName("Creda Retail");

        TransactionPrintDocument document = SaleInvoicePrintLayout.document(invoice, settings);
        Path output = Files.createTempFile("transaction-b2b-", ".pdf");
        try {
            TransactionPdfExporter.export(document, settings, output.toFile());
            try (PDDocument pdf = PDDocument.load(output.toFile())) {
                String text = new PDFTextStripper().getText(pdf);
                assertTrue(text.contains("27AAACF8912C1ZN"), "B2B customer GSTIN should be present in PDF");
            }
        } finally {
            Files.deleteIfExists(output);
        }
    }
}
