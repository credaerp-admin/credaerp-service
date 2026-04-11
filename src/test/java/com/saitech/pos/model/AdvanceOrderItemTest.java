package com.saitech.pos.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AdvanceOrderItemTest {

    @Test
    void fulfilledQuantityUsesReservedOrProcuredWhicheverIsHigher() {
        AdvanceOrderItem item = new AdvanceOrderItem();
        item.setQuantity(10);
        item.setReservedQuantity(4);
        item.setProcuredQuantity(7);

        assertEquals(7, item.getFulfilledQuantity());
        assertEquals(3, item.getOutstandingQuantity());
    }

    @Test
    void outstandingQuantityNeverDropsBelowZero() {
        AdvanceOrderItem item = new AdvanceOrderItem();
        item.setQuantity(5);
        item.setReservedQuantity(6);
        item.setProcuredQuantity(2);

        assertEquals(6, item.getFulfilledQuantity());
        assertEquals(0, item.getOutstandingQuantity());
    }
}
