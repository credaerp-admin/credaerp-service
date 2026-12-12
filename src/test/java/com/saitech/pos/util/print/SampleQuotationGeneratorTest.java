package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.Quotation;
import com.saitech.pos.model.QuotationItem;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SampleQuotationGeneratorTest {

    @Test
    void generateSampleRetailQuotation() throws Exception {
        CompanySettings cs = new CompanySettings();
        cs.setPharmacyName("CREDA APPAREL & GARMENTS");
        cs.setBusinessVertical("RETAIL");
        cs.setAddress("Shop 104, Fashion Galleria, MG Road, Mumbai 400001");
        cs.setPhone("+91 98765 43210");
        cs.setEmail("orders@credaapparel.com");
        cs.setGstin("27AABCS1429B1Z5");
        cs.setGstRegistered(true);

        Quotation quote = new Quotation();
        quote.setQuotationNo("QUO-2026-00042");
        quote.setQuotationType("QUOTATION");
        quote.setQuotationDate(LocalDateTime.now());
        quote.setValidUntilDate(LocalDate.now().plusDays(15));
        quote.setCustomerName("Rajesh Kumar (Fashion Hub)");
        quote.setCustomerPhone("+91 98200 12345");
        quote.setCustomerGstin("27AAACF8912C1ZN");
        quote.setStatus("ACTIVE");
        quote.setNotes("Payment Terms: 50% advance upon order confirmation, balance on delivery.\nDelivery within 7 working days via express logistics.");

        List<QuotationItem> items = new ArrayList<>();
        
        QuotationItem item1 = new QuotationItem();
        item1.setItemName("Classic Oxford Cotton Shirt [L / Sky Blue]");
        item1.setHsnCode("620520");
        item1.setRate(new BigDecimal("1200.00"));
        item1.setQuantity(10);
        item1.setDiscountPercent(new BigDecimal("10.00"));
        item1.setDiscountAmount(new BigDecimal("1200.00"));
        item1.setTaxableValue(new BigDecimal("10800.00"));
        item1.setTaxPercent(new BigDecimal("5.00"));
        item1.setCgstAmount(new BigDecimal("270.00"));
        item1.setSgstAmount(new BigDecimal("270.00"));
        item1.setNetAmount(new BigDecimal("11340.00"));
        items.add(item1);

        QuotationItem item2 = new QuotationItem();
        item2.setItemName("Classic Oxford Cotton Shirt [XL / White]");
        item2.setHsnCode("620520");
        item2.setRate(new BigDecimal("1200.00"));
        item2.setQuantity(5);
        item2.setDiscountPercent(new BigDecimal("10.00"));
        item2.setDiscountAmount(new BigDecimal("600.00"));
        item2.setTaxableValue(new BigDecimal("5400.00"));
        item2.setTaxPercent(new BigDecimal("5.00"));
        item2.setCgstAmount(new BigDecimal("135.00"));
        item2.setSgstAmount(new BigDecimal("135.00"));
        item2.setNetAmount(new BigDecimal("5670.00"));
        items.add(item2);

        QuotationItem item3 = new QuotationItem();
        item3.setItemName("Slim Stretch Denim Jeans [32 / Dark Wash]");
        item3.setHsnCode("620342");
        item3.setRate(new BigDecimal("2200.00"));
        item3.setQuantity(8);
        item3.setDiscountPercent(new BigDecimal("5.00"));
        item3.setDiscountAmount(new BigDecimal("880.00"));
        item3.setTaxableValue(new BigDecimal("16720.00"));
        item3.setTaxPercent(new BigDecimal("5.00"));
        item3.setCgstAmount(new BigDecimal("418.00"));
        item3.setSgstAmount(new BigDecimal("418.00"));
        item3.setNetAmount(new BigDecimal("17556.00"));
        items.add(item3);

        quote.setItems(items);
        quote.setTotalAmount(new BigDecimal("35600.00"));
        quote.setDiscountAmount(new BigDecimal("2680.00"));
        quote.setTaxableAmount(new BigDecimal("32920.00"));
        quote.setCgstAmount(new BigDecimal("823.00"));
        quote.setSgstAmount(new BigDecimal("823.00"));
        quote.setIgstAmount(BigDecimal.ZERO);
        quote.setNetAmount(new BigDecimal("34566.00"));

        TransactionPrintDocument doc = QuotationPrintLayout.document(quote, cs);
        File destFile = new File("/Users/saikatmac/.gemini/antigravity/brain/ca6c1396-e465-43bd-82af-78609029f627/sample_quotation.pdf");
        TransactionPdfExporter.export(doc, cs, destFile);

        assertTrue(destFile.exists());
        assertTrue(destFile.length() > 0);
        System.out.println("Generated sample quotation at: " + destFile.getAbsolutePath() + " (" + destFile.length() + " bytes)");

        // Also test Thermal 80mm PDF generation
        File thermalFile = File.createTempFile("thermal_quotation_test_", ".pdf");
        thermalFile.deleteOnExit();
        ThermalPdfExporter.export(doc, cs, thermalFile);
        assertTrue(thermalFile.exists());
        assertTrue(thermalFile.length() > 0);
        System.out.println("Generated sample thermal quotation at: " + thermalFile.getAbsolutePath() + " (" + thermalFile.length() + " bytes)");
    }
}
