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

    @Test
    void testParseDhivyamFabricsMultiLineInvoiceWithChargesAndRoundOff() {
        String invoiceText =
                "Tax Invoice\n" +
                "DHIVYAM FABRICS\n" +
                "GSTIN/UIN: 33AFYPT7929F1ZN\n" +
                "Invoice No. DF/242/26-27\n" +
                "e-Way Bill No. 522031407532\n" +
                "Dated 3-Jul-26\n" +
                "Sl No. Description of Goods HSN/SAC Quantity Rate per Amount\n" +
                "1 COLOUR FABRICS 60062200 100.75 KGS 265.00 KGS 26,698.75\n" +
                "34\" AIRTEX WHITE\n" +
                "2 COLOUR FABRICS 60062200 41.30 KGS 320.00 KGS 13,216.00\n" +
                "36\" L/K BOTTLE GREEN\n" +
                "12 COLOUR FABRICS 60062200 0.50 KGS 300.00 KGS 150.00\n" +
                "Rate of Duty : 5%\n" +
                "WHITE\n" +
                "13 COLLAR 61178090 0.25 KGS 400.00 KGS 100.00\n" +
                "14 PLASTIC COVERS 39232100 500 NOS 5.20 NOS 2,600.00\n" +
                "OUTPUT IGST@5% 3,390.28\n" +
                "BUNDLING CHARGES 1,200.00\n" +
                "Round Off 0.47\n" +
                "Total 142.80 KGS 72,396.00\n" +
                "HSN/SAC Taxable Value Rate Amount\n" +
                "60062200 65,105.25 5% 3,255.26\n";

        InvoiceExtractedData data = HeuristicParser.parseRawText(invoiceText);

        assertEquals("DHIVYAM FABRICS", data.getVendorName());
        assertEquals("33AFYPT7929F1ZN", data.getVendorGstin());
        assertEquals("DF/242/26-27", data.getInvoiceNumber());
        assertEquals("3-Jul-26", data.getInvoiceDate());
        assertEquals("522031407532", data.getEWayBillNo());
        assertEquals(0, new BigDecimal("3390.28").compareTo(data.getTaxAmount()));
        assertEquals(0, new BigDecimal("1200.00").compareTo(data.getOtherCharges()));
        assertEquals("BUNDLING CHARGES", data.getOtherChargesReason());
        assertEquals(0, new BigDecimal("0.47").compareTo(data.getRoundOff()));
        assertEquals(0, new BigDecimal("72396.00").compareTo(data.getGrandTotal()));

        assertEquals(5, data.getItems().size());

        InvoiceLineItem line1 = data.getItems().get(0);
        assertEquals("COLOUR FABRICS - 34\" AIRTEX WHITE", line1.getItemName());
        assertEquals("60062200", line1.getHsnCode());
        assertEquals("KGS", line1.getUom());
        assertEquals(0, new BigDecimal("100.75").compareTo(line1.getEffectiveDecimalQuantity()));
        assertEquals(0, new BigDecimal("265.00").compareTo(line1.getPurchaseRate()));
        assertEquals(0, new BigDecimal("1000").compareTo(line1.getEffectivePackSize()));
        assertEquals(0, new BigDecimal("5").compareTo(line1.getTaxPercent()));

        InvoiceLineItem line12 = data.getItems().get(2);
        assertEquals("COLOUR FABRICS - WHITE", line12.getItemName());
        assertEquals(0, new BigDecimal("0.50").compareTo(line12.getEffectiveDecimalQuantity()));
        assertEquals(0, new BigDecimal("5").compareTo(line12.getTaxPercent()));

        InvoiceLineItem line13 = data.getItems().get(3);
        assertEquals("COLLAR", line13.getItemName());
        assertEquals(0, new BigDecimal("0.25").compareTo(line13.getEffectiveDecimalQuantity()));

        InvoiceLineItem line14 = data.getItems().get(4);
        assertEquals("PLASTIC COVERS", line14.getItemName());
        assertEquals("NOS", line14.getUom());
        assertEquals(500, line14.getQuantity());
        assertEquals(0, new BigDecimal("1").compareTo(line14.getEffectivePackSize()));
    }

    @Test
    void testPdfBoxSkipsEWayBillDuplicatePage() throws Exception {
        java.io.File tempPdf = java.io.File.createTempFile("test_eway_skip_", ".pdf");
        tempPdf.deleteOnExit();
        try (org.apache.pdfbox.pdmodel.PDDocument doc = new org.apache.pdfbox.pdmodel.PDDocument()) {
            // Page 1: Invoice
            org.apache.pdfbox.pdmodel.PDPage p1 = new org.apache.pdfbox.pdmodel.PDPage();
            doc.addPage(p1);
            try (org.apache.pdfbox.pdmodel.PDPageContentStream cs = new org.apache.pdfbox.pdmodel.PDPageContentStream(doc, p1)) {
                cs.beginText();
                cs.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 11);
                cs.newLineAtOffset(50, 720);
                cs.showText("DHIVYAM FABRICS");
                cs.newLineAtOffset(0, -16);
                cs.showText("Invoice No. DF/242/26-27");
                cs.newLineAtOffset(0, -16);
                cs.showText("1 COLOUR FABRICS 60062200 100.75 KGS 265.00 KGS 26698.75");
                cs.newLineAtOffset(0, -16);
                cs.showText("34 AIRTEX WHITE");
                cs.endText();
            }
            // Page 2: e-Way Bill duplicate copy (must be ignored!)
            org.apache.pdfbox.pdmodel.PDPage p2 = new org.apache.pdfbox.pdmodel.PDPage();
            doc.addPage(p2);
            try (org.apache.pdfbox.pdmodel.PDPageContentStream cs = new org.apache.pdfbox.pdmodel.PDPageContentStream(doc, p2)) {
                cs.beginText();
                cs.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 11);
                cs.newLineAtOffset(50, 720);
                cs.showText("1. e-Way Bill Details");
                cs.newLineAtOffset(0, -16);
                cs.showText("e-Way Bill No: 522031407532");
                cs.newLineAtOffset(0, -16);
                cs.showText("3. Goods Details");
                cs.newLineAtOffset(0, -16);
                cs.showText("1 COLOUR FABRICS 60062200 100.75 KGS 265.00 KGS 26698.75");
                cs.endText();
            }
            doc.save(tempPdf);
        }

        PDFBoxParser parser = new PDFBoxParser();
        InvoiceExtractedData result = parser.parse(tempPdf);
        assertEquals(1, result.getItems().size(), "e-Way Bill duplicate page must be ignored");
        assertEquals("522031407532", result.getEWayBillNo());
    }

    @Test
    void testGeminiJsonParserHandlesFractionalKgsQuantities() {
        String json = """
                {
                  "vendorName": "DHIVYAM FABRICS",
                  "vendorGstin": "33AFYPT7929F1ZN",
                  "invoiceNumber": "DF/242/26-27",
                  "invoiceDate": "3-Jul-26",
                  "eWayBillNo": "522031407532",
                  "otherCharges": 1200.00,
                  "otherChargesReason": "BUNDLING CHARGES",
                  "roundOff": 0.47,
                  "taxAmount": 3390.28,
                  "grandTotal": 72396.00,
                  "items": [
                    {
                      "itemName": "COLOUR FABRICS - 34\\" AIRTEX WHITE",
                      "hsnCode": "60062200",
                      "uom": "KGS",
                      "quantity": 100.75,
                      "purchaseRate": 265.00,
                      "mrp": 0,
                      "taxPercent": 5,
                      "igstPercent": 5
                    },
                    {
                      "itemName": "CUFF",
                      "hsnCode": "61178090",
                      "uom": "KGS",
                      "quantity": 0.50,
                      "purchaseRate": 400.00,
                      "mrp": 0,
                      "taxPercent": 5,
                      "igstPercent": 5
                    }
                  ]
                }
                """;

        InvoiceExtractedData data = GeminiVisionClient.parseExtractedJson(json);
        assertEquals("522031407532", data.getEWayBillNo());
        assertEquals(0, new BigDecimal("1200.00").compareTo(data.getOtherCharges()));
        assertEquals("BUNDLING CHARGES", data.getOtherChargesReason());
        assertEquals(0, new BigDecimal("0.47").compareTo(data.getRoundOff()));
        assertEquals(2, data.getItems().size());
        assertEquals(0, new BigDecimal("100.75").compareTo(data.getItems().get(0).getEffectiveDecimalQuantity()));
        assertEquals(0, new BigDecimal("1000").compareTo(data.getItems().get(0).getEffectivePackSize()));
        assertEquals(0, new BigDecimal("0.50").compareTo(data.getItems().get(1).getEffectiveDecimalQuantity()));
        assertEquals(0, new BigDecimal("1000").compareTo(data.getItems().get(1).getEffectivePackSize()));
    }

    @Test
    void testGeminiJsonMapsSaltAliasToGenericName() {
        InvoiceExtractedData data = GeminiVisionClient.parseExtractedJson("""
                {"items":[{"itemName":"Vertin 16 Tablet","salt":"Betahistine Dihydrochloride 16 mg"}]}
                """);

        assertEquals("Betahistine Dihydrochloride 16 mg", data.getItems().get(0).getGenericName());
    }

    @Test
    void testExactFull14ItemVerbatimOcrOfDhivyamFabricsBill() {
        String page1 = """
                TAX INVOICE
                IRN : efad89f827b566b5d9b55a3244d8c842c2eeb19f8e95dfe7142d72b9c1bf4988
                Ack No. : 152626302274820
                Ack Date : 3-Jul-26
                e-Invoice
                DHIVYAM FABRICS
                7(1)/4(1),ELANGO NAGAR,3RD CROSS STREET,
                SV COLONY,TIRUPUR-641602
                GSTIN/UIN: 33AASFD5604P1ZZ
                State Name : Tamil Nadu, Code : 33
                Contact : +91-97877 71177
                Buyer (Bill to)
                Shri Enterprise
                Shop No 2, classic view apartment, Dashadrone,
                Dowari para, Opp to Meena Florence, PO:Rajarhat
                -Gopalpur, Kolkata-700136
                GSTIN/UIN : 19AHOPB6587E1ZZ
                State Name : West Bengal, Code : 19
                Invoice No. e-Way Bill No.
                DF/242/26-27 522031407532
                Dated
                3-Jul-26
                Sl Description of Goods HSN/SAC Quantity Rate per Amount
                No.
                1 COLOUR FABRICS 60062200 100.75 KGS 265.00 KGS 26,698.75
                34" AIRTEX WHITE
                2 COLOUR FABRICS 60062200 41.30 KGS 255.00 KGS 10,531.50
                34" AIRTEX BLACK
                3 COLOUR FABRICS 60062200 21.00 KGS 290.00 KGS 6,090.00
                36" L/K BOTTLE GREEN
                4 COLOUR FABRICS 60062200 21.00 KGS 290.00 KGS 6,090.00
                36" L/K COFF BROWN
                5 COLOUR FABRICS 60062200 21.00 KGS 235.00 KGS 4,935.00
                36" L/K BLACK
                6 COLOUR FABRICS 60062200 5.00 KGS 290.00 KGS 1,450.00
                36" L/K RED
                7 COLOUR FABRICS 60062200 0.50 KGS 265.00 KGS 132.50
                27" L/D BLACK
                8 COLOUR FABRICS 60062200 0.50 KGS 320.00 KGS 160.00
                27" L/D BOTTLE GREEN
                9 COLOUR FABRICS 60062200 0.25 KGS 320.00 KGS 80.00
                27" L/D RED
                10 COLLAR & CUFF SET 60062200 500 NOS 16.00 NOS 8,000.00
                Rate of Duty : 5%
                WHITE
                11 COLLAR & CUFF SET 60062200 200 NOS 15.00 NOS 3,000.00
                Rate of Duty : 5%
                BLACK
                12 COLOUR FABRICS 60062200 1.15 KGS 300.00 KGS 345.00
                HALF WHITE L/RIB
                13 COLOUR FABRICS 60062200 0.50 KGS 265.00 KGS 132.50
                NAVY L/RIB
                continued to page number 2
                SUBJECT TO TIRUPUR JURISDICTION
                This is a Computer Generated Invoice
                """;
        String page2 = """
                TAX INVOICE(Page 2)
                DHIVYAM FABRICS
                Invoice No. e-Way Bill No.
                DF/242/26-27 522031407532
                Dated
                3-Jul-26
                Sl Description of Goods HSN/SAC Quantity Rate per Amount
                No.
                14 COLOUR FABRICS 60062200 0.50 KGS 320.00 KGS 160.00
                27" L/D COFFEE BROWN
                67,805.25
                OUTPUT IGST@5% 5 % 3,390.28
                BUNDLING CHARGES 1,200.00
                Round Off 0.47
                Total 72,396.00
                Amount Chargeable (in words) E. & O.E
                Indian Rupees Seventy Two Thousand Three Hundred Ninety Six Only
                Taxable IGST Total
                Value Rate Amount Tax Amount
                67,805.25 5% 3,390.28 3,390.28
                Total: 67,805.25 3,390.28 3,390.28
                """;
        String page3EwayBill = """
                e-Way Bill
                1. e-Way Bill Details
                e-Way Bill No. : 522031407532 Mode : Generated Date : 3-Jul-26 3:57 PM
                3. Goods Details
                60062200 COLOUR FABRICS & COLOUR FABRICS 100.75 KGS 26,698.75 5
                """;

        assertTrue(PDFBoxParser.isEWayBillPage(page3EwayBill));
        assertFalse(PDFBoxParser.isEWayBillPage(page1));
        assertFalse(PDFBoxParser.isEWayBillPage(page2));

        InvoiceExtractedData data = HeuristicParser.parseRawText(page1 + "\n" + page2);
        assertEquals("DHIVYAM FABRICS", data.getVendorName());
        assertEquals("33AASFD5604P1ZZ", data.getVendorGstin());
        assertEquals("DF/242/26-27", data.getInvoiceNumber());
        assertEquals("3-Jul-26", data.getInvoiceDate());
        assertEquals("9787771177", data.getVendorPhone());
        assertEquals(14, data.getItems().size());

        // Line 14 must NOT have "67,805.25" appended to its description
        InvoiceLineItem line14 = data.getItems().get(13);
        assertEquals("COLOUR FABRICS - 27\" L/D COFFEE BROWN", line14.getItemName());
        assertEquals(0, new BigDecimal("0.50").compareTo(line14.getEffectiveDecimalQuantity()));
        assertEquals(0, new BigDecimal("320.00").compareTo(line14.getPurchaseRate()));

        // Line 10 & 11 distinct white/black collars in NOS
        assertEquals("COLLAR & CUFF SET - WHITE", data.getItems().get(9).getItemName());
        assertEquals("NOS", data.getItems().get(9).getUom());
        assertEquals(500, data.getItems().get(9).getQuantity());
        assertEquals("COLLAR & CUFF SET - BLACK", data.getItems().get(10).getItemName());
        assertEquals(200, data.getItems().get(10).getQuantity());

        // Reconcile subtotal from all 14 lines
        BigDecimal computedSub = BigDecimal.ZERO;
        for (InvoiceLineItem item : data.getItems()) {
            computedSub = computedSub.add(item.getPurchaseRate().multiply(item.getEffectiveDecimalQuantity()));
        }
        assertEquals(0, new BigDecimal("67805.25").compareTo(computedSub.setScale(2, java.math.RoundingMode.HALF_UP)));
        assertEquals(0, new BigDecimal("3390.28").compareTo(data.getTaxAmount()));
        assertEquals(0, new BigDecimal("1200.00").compareTo(data.getOtherCharges()));
        assertEquals("BUNDLING CHARGES", data.getOtherChargesReason());
        assertEquals(0, new BigDecimal("0.47").compareTo(data.getRoundOff()));
        assertEquals(0, new BigDecimal("72396.00").compareTo(data.getGrandTotal()));
    }
}
