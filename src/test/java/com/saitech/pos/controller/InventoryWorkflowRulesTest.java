package com.saitech.pos.controller;

import com.saitech.pos.model.Item;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryWorkflowRulesTest {

    @Test
    void itemFormRejectsInvalidPricingCombinations() {
        String errors = ItemFormController.validatePricingRules("100", "120", "-1", "0", "-5", "-10");

        assertTrue(errors.contains("Sale Rate cannot exceed MRP."));
        assertTrue(errors.contains("Reorder Level cannot be negative."));
        assertTrue(errors.contains("Markup Percentage cannot be negative."));
        assertTrue(errors.contains("Cess Percentage cannot be negative."));
    }

    @Test
    void inventoryCsvSplitPreservesQuotedCommas() {
        String[] row = InventoryController.splitCsvLine("ABC123,3004,\"AMOXICILLIN, CAPSULE\",MFR,GEN,50,45,10,5,false");

        assertEquals(10, row.length);
        assertArrayEquals(new String[]{
                "ABC123", "3004", "\"AMOXICILLIN, CAPSULE\"", "MFR", "GEN", "50", "45", "10", "5", "false"
        }, row);
    }

    @Test
    void stockEntryBulkImportRequiresExactMatchWhenBarcodeMissing() {
        Item alpha = new Item();
        alpha.setId(1);
        alpha.setName("Alpha 500");

        Item alphaPlus = new Item();
        alphaPlus.setId(2);
        alphaPlus.setName("Alpha Plus");

        assertEquals(alpha,
                StockEntryController.resolveBulkImportItem("Alpha 500", null, List.of(alpha, alphaPlus)));
        assertNull(StockEntryController.resolveBulkImportItem("Alpha", null, List.of(alpha, alphaPlus)));
        assertNull(StockEntryController.resolveBulkImportItem("Missing", null, List.of(alpha)));
    }

    @Test
    void inventoryCsvImportParsesExportedNineColumnFormat() {
        String[] header = InventoryController.splitCsvLine(
                "Barcode,HSN,Medicine Name,Manufacturer,Generic,MRP,Stock,Min Level,Rx Required");
        boolean hasSaleRate = InventoryController.hasSaleRateColumn(header);
        assertEquals(false, hasSaleRate);

        String[] row = InventoryController.splitCsvLine(
                "890397417763,30049071,JANUVIA 100MG TABLET,MSD PHARMACEUTICALS PVT LTD,Sitagliptin (100mg),304,14,7,TRUE");
        InventoryController.ParsedCsvRow parsed = InventoryController.parseCsvImportRow(row, hasSaleRate, 9);

        assertEquals("890397417763", parsed.barcode());
        assertEquals("30049071", parsed.hsn());
        assertEquals("JANUVIA 100MG TABLET", parsed.name());
        assertEquals(new java.math.BigDecimal("304"), parsed.mrp());
        assertNull(parsed.sellingRate());
        assertEquals(7, parsed.reorderLevel());
        assertTrue(parsed.prescriptionRequired());
    }

    @Test
    void inventoryCsvImportParsesTenColumnFormatWithSaleRate() {
        String[] header = InventoryController.splitCsvLine(
                "Barcode,HSN,Medicine Name,Manufacturer,Generic,MRP,Sale Rate,Stock,Min Level,Rx Required");
        boolean hasSaleRate = InventoryController.hasSaleRateColumn(header);
        assertTrue(hasSaleRate);

        String[] row = InventoryController.splitCsvLine(
                "ABC123,3004,\"AMOXICILLIN, CAPSULE\",MFR,GEN,50,45,10,5,false");
        InventoryController.ParsedCsvRow parsed = InventoryController.parseCsvImportRow(row, hasSaleRate, 10);

        assertEquals("ABC123", parsed.barcode());
        assertEquals("3004", parsed.hsn());
        assertEquals("AMOXICILLIN, CAPSULE", parsed.name());
        assertEquals(new java.math.BigDecimal("50"), parsed.mrp());
        assertEquals(new java.math.BigDecimal("45"), parsed.sellingRate());
        assertEquals(5, parsed.reorderLevel());
        assertEquals(false, parsed.prescriptionRequired());
    }

    @Test
    void openingStockSampleCsvIsValidForPharmacyAndRetailModes() {
        String pharmacyCsv = StockEntryController.buildSampleOpeningStockCsv(true);
        String[] pLines = pharmacyCsv.split("\n");
        assertTrue(pLines.length >= 6);
        assertTrue(pLines[0].toLowerCase().contains("item"));
        for (int i = 1; i < pLines.length; i++) {
            String[] cols = InventoryController.splitCsvLine(pLines[i]);
            assertEquals(7, cols.length);
            StockEntryController.parseExpiryMonthYear(cols[2]);
            assertTrue(Integer.parseInt(cols[3]) > 0);
        }

        String retailCsv = StockEntryController.buildSampleOpeningStockCsv(false);
        String[] rLines = retailCsv.split("\n");
        assertTrue(rLines.length >= 5);
        assertTrue(rLines[0].toLowerCase().contains("item"));
        for (int i = 1; i < rLines.length; i++) {
            String[] cols = InventoryController.splitCsvLine(rLines[i]);
            assertEquals(7, cols.length);
            assertEquals("", cols[2]); // Blank expiry allowed for retail apparel
            assertTrue(Integer.parseInt(cols[3]) > 0);
        }
    }

    @Test
    void retailProcuredItemAllowsZeroMrpAndSaleRateWhenPurchaseRatePresent() {
        // Retail item created from vendor bill (Purchase Rate present, MRP & Sale Rate blank) -> valid
        assertEquals("", ItemFormController.validatePricingRules("", "", "0", "1", "", "", "265.00", false));

        // Retail item with Sale Price only and no MRP (unbranded clothing) -> valid
        assertEquals("", ItemFormController.validatePricingRules("", "399.00", "0", "1", "", "", "265.00", false));

        // Retail item with all 3 rates missing -> rejected
        String missingAll = ItemFormController.validatePricingRules("", "", "0", "1", "", "", "", false);
        assertTrue(missingAll.contains("Purchase Rate"));

        // Pharmacy still strictly enforces MRP > 0 and Sale Rate > 0
        String pharmaMissing = ItemFormController.validatePricingRules("", "", "0", "1", "", "", "24.00", true);
        assertTrue(pharmaMissing.contains("MRP"));
        assertTrue(pharmaMissing.contains("Sale Rate"));
    }

    @Test
    void physicalStockAdjustmentDisplaysAndEditsDecimalKgUnits() {
        StockAdjustmentController.AdjustmentItem kgItem = new StockAdjustmentController.AdjustmentItem();
        kgItem.setItemName("COLOUR FABRICS - 34\" AIRTEX WHITE");
        kgItem.setUnitRatio(new java.math.BigDecimal("1000"));
        kgItem.setUnitCode("KGS");
        kgItem.setSystemStock(100750);
        kgItem.setPhysicalStock(100750);

        assertTrue(kgItem.isDecimalMeasurement());
        assertEquals("100.75 KGS", kgItem.getSystemDisplay());
        assertEquals("100.75", kgItem.getPhysicalInputDisplay());
        assertEquals("0", kgItem.getDifferenceDisplay());

        // Edit physical count to 100.5 KGS -> difference -0.25 KGS (-250 base units)
        assertTrue(kgItem.applyPhysicalStockInput("100.5"));
        assertEquals(100500, kgItem.getPhysicalStock());
        assertEquals(-250, kgItem.getDifference());
        assertEquals("-0.25 KGS", kgItem.getDifferenceDisplay());

        // Edit with unit suffix typed ("102 KGS") -> +1.25 KGS (+1250 base units)
        assertTrue(kgItem.applyPhysicalStockInput("102 KGS"));
        assertEquals(102000, kgItem.getPhysicalStock());
        assertEquals(1250, kgItem.getDifference());
        assertEquals("+1.25 KGS", kgItem.getDifferenceDisplay());

        // Negative input rejected and resets to systemStock
        assertFalse(kgItem.applyPhysicalStockInput("-0.5"));
        assertEquals(100750, kgItem.getPhysicalStock());
        assertEquals("0", kgItem.getDifferenceDisplay());

        // Discrete piece unit (NOS) remains plain integer
        StockAdjustmentController.AdjustmentItem nosItem = new StockAdjustmentController.AdjustmentItem();
        nosItem.setUnitRatio(java.math.BigDecimal.ONE);
        nosItem.setUnitCode("NOS");
        nosItem.setSystemStock(200);
        nosItem.setPhysicalStock(200);
        assertFalse(nosItem.isDecimalMeasurement());
        assertEquals("200", nosItem.getSystemDisplay());
        assertEquals("200", nosItem.getPhysicalInputDisplay());
        assertTrue(nosItem.applyPhysicalStockInput("195"));
        assertEquals(-5, nosItem.getDifference());
        assertEquals("-5", nosItem.getDifferenceDisplay());
    }

    @Test
    void stockEntryParsesDecimalKgIntoBaseSubUnitsAndFormatsDisplay() {
        com.saitech.pos.model.Item kgItem = new com.saitech.pos.model.Item();
        kgItem.setName("COLOUR FABRICS - 27\" L/D BLACK");
        kgItem.setPackSize(new java.math.BigDecimal("1000"));
        kgItem.setRatio(new java.math.BigDecimal("1000"));
        kgItem.setUnitCode("KGS");
        kgItem.setCurrentStock(500);

        assertEquals("0.5 KGS", com.saitech.pos.util.PharmacyQuantityUtil.formatStockWithUnit(
                kgItem.getCurrentStock(), kgItem.getEffectivePackSize(), kgItem.getUnitCode()));
        assertEquals(500, StockEntryController.parseStockEntryBaseUnits("0.50", kgItem));
        assertEquals(10250, StockEntryController.parseStockEntryBaseUnits("10.25", kgItem));

        com.saitech.pos.model.Item nosItem = new com.saitech.pos.model.Item();
        nosItem.setName("COLLAR & CUFF SET - BLACK");
        nosItem.setPackSize(java.math.BigDecimal.ONE);
        nosItem.setUnitCode("NOS");
        nosItem.setCurrentStock(200);

        assertEquals("200", com.saitech.pos.util.PharmacyQuantityUtil.formatStockWithUnit(
                nosItem.getCurrentStock(), nosItem.getEffectivePackSize(), nosItem.getUnitCode()));
        assertEquals(200, StockEntryController.parseStockEntryBaseUnits("200", nosItem));
    }
}
