package com.saitech.pos.service;

import com.saitech.pos.model.InvoiceExtractedData;
import com.saitech.pos.model.InvoiceLineItem;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class HeuristicParserTest {

    @Test
    void testParseGstinAndInvoiceDetails() {
        String ocrText = "APEX DISTRIBUTORS\n" +
                "GSTIN: 19AAACA1234A1Z5\n" +
                "Invoice No: INV-2026-991\n" +
                "Date: 15/06/2026\n" +
                "Phone: 9876543210\n";

        InvoiceExtractedData result = HeuristicParser.parseRawText(ocrText);

        assertEquals("19AAACA1234A1Z5", result.getVendorGstin());
        assertEquals("INV-2026-991", result.getInvoiceNumber());
        assertEquals("15/06/2026", result.getInvoiceDate());
        assertEquals("APEX DISTRIBUTORS", result.getVendorName());
        assertEquals("9876543210", result.getVendorPhone());
    }

    @Test
    void testParseLineItems() {
        String ocrText = "APEX DISTRIBUTORS\n" +
                "GSTIN: 19AAACA1234A1Z5\n" +
                "Paracetamol 650mg 100 12.50 15.00 12%\n" +
                "Amoxicillin 500mg Batch: AMX551 EXP: 08/28 50 25.00 30.00 18%\n";

        InvoiceExtractedData result = HeuristicParser.parseRawText(ocrText);
        assertNotNull(result.getItems());
        assertEquals(2, result.getItems().size());

        InvoiceLineItem item1 = result.getItems().get(0);
        assertEquals("Paracetamol 650mg", item1.getItemName());
        assertEquals(100, item1.getQuantity());
        assertEquals(0, new BigDecimal("12.50").compareTo(item1.getPurchaseRate()));
        assertEquals(0, new BigDecimal("15.00").compareTo(item1.getMrp()));
        assertEquals(0, new BigDecimal("12").compareTo(item1.getTaxPercent()));

        InvoiceLineItem item2 = result.getItems().get(1);
        assertEquals("Amoxicillin 500mg", item2.getItemName());
        assertEquals("AMX551", item2.getBatchNo());
        assertEquals("08/28", item2.getExpiryDate());
        assertEquals(50, item2.getQuantity());
        assertEquals(0, new BigDecimal("25.00").compareTo(item2.getPurchaseRate()));
        assertEquals(0, new BigDecimal("30.00").compareTo(item2.getMrp()));
        assertEquals(0, new BigDecimal("18").compareTo(item2.getTaxPercent()));
    }
}
