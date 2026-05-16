package com.saitech.pos.controller;

import com.saitech.pos.model.Item;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InventoryWorkflowRulesTest {

    @Test
    void itemFormRejectsInvalidPricingCombinations() {
        String errors = ItemFormController.validatePricingRules("100", "120", "-1", "0", "-5", "-10");

        assertTrue(errors.contains("Sale Rate cannot exceed MRP."));
        assertTrue(errors.contains("Reorder Level cannot be negative."));
        assertTrue(errors.contains("Ratio must be greater than zero."));
        assertTrue(errors.contains("Markup Percentage cannot be negative."));
        assertTrue(errors.contains("Cess Percentage cannot be negative."));
    }

    @Test
    void itemFormRequiresRatio() {
        String errors = ItemFormController.validatePricingRules("100", "90", "1", "", "5", "");

        assertTrue(errors.contains("Ratio is required."));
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
}
