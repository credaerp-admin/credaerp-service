package com.saitech.pos.controller;

import com.saitech.pos.model.ItemBatch;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class POSInventoryGuardLogicTest {

    @Test
    void sellableBatchMustBeInStockAndNotExpired() {
        ItemBatch sellable = new ItemBatch();
        sellable.setQuantity(5);
        sellable.setExpiryDate(LocalDate.now().plusDays(30));

        ItemBatch expired = new ItemBatch();
        expired.setQuantity(5);
        expired.setExpiryDate(LocalDate.now().minusDays(1));

        ItemBatch empty = new ItemBatch();
        empty.setQuantity(0);
        empty.setExpiryDate(LocalDate.now().plusDays(30));

        assertTrue(POSController.isBatchSellable(sellable, LocalDate.now()));
        assertFalse(POSController.isBatchSellable(expired, LocalDate.now()));
        assertFalse(POSController.isBatchSellable(empty, LocalDate.now()));
    }

    @Test
    void filtersOnlySellableBatches() {
        ItemBatch sellable = new ItemBatch();
        sellable.setBatchNo("A");
        sellable.setQuantity(5);
        sellable.setExpiryDate(LocalDate.now().plusDays(5));

        ItemBatch expired = new ItemBatch();
        expired.setBatchNo("B");
        expired.setQuantity(5);
        expired.setExpiryDate(LocalDate.now().minusDays(1));

        List<ItemBatch> filtered = POSController.filterSellableBatches(List.of(sellable, expired), LocalDate.now());

        assertEquals(1, filtered.size());
        assertEquals("A", filtered.get(0).getBatchNo());
    }

    @Test
    void detectsOversellAgainstAvailableBatchQuantity() {
        assertFalse(POSController.exceedsAvailableQuantity(5, 5));
        assertTrue(POSController.exceedsAvailableQuantity(6, 5));
        assertFalse(POSController.exceedsAvailableQuantity(1, Integer.MAX_VALUE));
    }
}
