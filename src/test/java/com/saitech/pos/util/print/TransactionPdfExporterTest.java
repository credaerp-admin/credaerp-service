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
            }
        } finally {
            Files.deleteIfExists(output);
        }
    }
}
