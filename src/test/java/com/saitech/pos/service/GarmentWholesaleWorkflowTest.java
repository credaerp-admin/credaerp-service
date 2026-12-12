package com.saitech.pos.service;

import com.saitech.pos.model.Customer;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.model.SaleItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class GarmentWholesaleWorkflowTest {

    @Test
    @DisplayName("Verify Item Garment Specs: Season, GSM, Composition getters and setters")
    void testItemGarmentSpecs() {
        Item item = new Item();
        item.setName("Men's Premium Cotton Formal Shirt");
        item.setHsnCode("62052000");
        item.setSeason("Summer 2026");
        item.setGsm("180");
        item.setComposition("100% Giza Cotton");

        assertEquals("Summer 2026", item.getSeason());
        assertEquals("180", item.getGsm());
        assertEquals("100% Giza Cotton", item.getComposition());
    }

    @Test
    @DisplayName("Verify Customer Credit Period: creditPeriodDays defaults to 0 and accepts wholesale payment terms")
    void testCustomerCreditPeriodDays() {
        Customer retailCust = new Customer();
        assertEquals(0, retailCust.getCreditPeriodDays(), "Default credit period should be 0 days");

        Customer wholesaleCust = new Customer();
        wholesaleCust.setName("Metro Garment Distributors");
        wholesaleCust.setCustomerType("WHOLESALE");
        wholesaleCust.setCreditPeriodDays(45);

        assertEquals(45, wholesaleCust.getCreditPeriodDays());
    }

    @Test
    @DisplayName("Verify Wholesale Size-Run Matrix: aggregation of multiple variant quantities")
    void testBulkSizeRunSelection() {
        ItemVariant small = ItemVariant.builder()
                .id(101)
                .itemId(1)
                .color("Navy Blue")
                .size("38")
                .sku("SHIRT-BLU-38")
                .wholesaleRate(new BigDecimal("750.00"))
                .mrp(new BigDecimal("1200.00"))
                .currentStock(50)
                .build();

        ItemVariant medium = ItemVariant.builder()
                .id(102)
                .itemId(1)
                .color("Navy Blue")
                .size("40")
                .sku("SHIRT-BLU-40")
                .wholesaleRate(new BigDecimal("750.00"))
                .mrp(new BigDecimal("1200.00"))
                .currentStock(60)
                .build();

        ItemVariant large = ItemVariant.builder()
                .id(103)
                .itemId(1)
                .color("Navy Blue")
                .size("42")
                .sku("SHIRT-BLU-42")
                .wholesaleRate(new BigDecimal("750.00"))
                .mrp(new BigDecimal("1200.00"))
                .currentStock(40)
                .build();

        Map<ItemVariant, Integer> bulkSelection = new HashMap<>();
        bulkSelection.put(small, 12);   // 1 dozen
        bulkSelection.put(medium, 24);  // 2 dozen
        bulkSelection.put(large, 12);   // 1 dozen

        int totalPieces = bulkSelection.values().stream().mapToInt(Integer::intValue).sum();
        assertEquals(48, totalPieces, "Total pieces for 4 dozen size-run must equal 48");

        BigDecimal totalWholesaleValue = bulkSelection.entrySet().stream()
                .map(e -> e.getKey().getWholesaleRate().multiply(new BigDecimal(e.getValue())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        assertEquals(new BigDecimal("36000.00"), totalWholesaleValue, "48 pcs * 750 = 36,000");
    }

    @Test
    @DisplayName("Verify E-Way Bill Rule: Threshold Check at ₹50,000")
    void testEWayBillThreshold() {
        BigDecimal statutoryThreshold = new BigDecimal("50000");

        BigDecimal invoiceBelowThreshold = new BigDecimal("49999.00");
        assertFalse(invoiceBelowThreshold.compareTo(statutoryThreshold) >= 0);

        BigDecimal invoiceAtThreshold = new BigDecimal("50000.00");
        assertTrue(invoiceAtThreshold.compareTo(statutoryThreshold) >= 0);

        BigDecimal invoiceAboveThreshold = new BigDecimal("125000.00");
        assertTrue(invoiceAboveThreshold.compareTo(statutoryThreshold) >= 0);
    }
}
