package com.saitech.pos.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AdvanceOrderWorkflowUtilTest {

    @Test
    void formatHoldNotesRoundTripsOrderIdAndOrderNumber() {
        String notes = AdvanceOrderWorkflowUtil.formatHoldNotes(42, "AO-00042");
        AdvanceOrderWorkflowUtil.AdvanceOrderReference reference =
                AdvanceOrderWorkflowUtil.extractReference(notes);

        assertEquals(42, reference.orderId());
        assertEquals("AO-00042", reference.orderNo());
    }

    @Test
    void extractReferenceSupportsLegacyAdvanceOrderNotes() {
        AdvanceOrderWorkflowUtil.AdvanceOrderReference reference =
                AdvanceOrderWorkflowUtil.extractReference("Advance Order: AO-00125");

        assertNull(reference.orderId());
        assertEquals("AO-00125", reference.orderNo());
    }

    @Test
    void extractReferenceReturnsEmptyReferenceForPlainNotes() {
        AdvanceOrderWorkflowUtil.AdvanceOrderReference reference =
                AdvanceOrderWorkflowUtil.extractReference("Held from POS terminal");

        assertNull(reference.orderId());
        assertNull(reference.orderNo());
    }
}
