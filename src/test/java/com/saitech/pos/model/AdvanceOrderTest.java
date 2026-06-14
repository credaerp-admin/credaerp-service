package com.saitech.pos.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdvanceOrderTest {

    @Test
    void isReadyForConversionOnlyWhenEntireOrderIsBillable() {
        AdvanceOrder order = new AdvanceOrder();

        order.setStatus("STOCK_AVAILABLE");
        assertFalse(order.isReadyForConversion());

        order.setStatus("READY_FOR_PICKUP");
        assertTrue(order.isReadyForConversion());

        order.setStatus("PARTIALLY_READY");
        assertFalse(order.isReadyForConversion());

        order.setStatus("PROCUREMENT_NEEDED");
        assertFalse(order.isReadyForConversion());
    }
}
