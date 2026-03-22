package com.saitech.pos.dao;

import com.saitech.pos.model.Shortage;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShortageFulfillmentLogicTest {

    @Test
    void prioritizesOrderedShortagesBeforePendingOnReceipt() {
        Shortage pending = shortage(1, "Pending", 2, 0, LocalDateTime.of(2026, 3, 20, 9, 0));
        Shortage orderedA = shortage(2, "Ordered", 3, 0, LocalDateTime.of(2026, 3, 20, 8, 0));
        Shortage orderedB = shortage(3, "Ordered", 4, 1, LocalDateTime.of(2026, 3, 20, 10, 0));

        List<ShortageDAO.FulfillmentStep> plan = ShortageDAO.planFulfillment(List.of(pending, orderedB, orderedA), 5);

        assertEquals(2, plan.size());
        assertEquals(2, plan.get(0).shortageId());
        assertEquals(3, plan.get(0).allocatedQty());
        assertEquals("Fulfilled", plan.get(0).newStatus());

        assertEquals(3, plan.get(1).shortageId());
        assertEquals(2, plan.get(1).allocatedQty());
        assertEquals(3, plan.get(1).newFulfilledQty());
        assertEquals("Partially Fulfilled", plan.get(1).newStatus());
    }

    @Test
    void ignoresAlreadySatisfiedShortagesAndStopsAtAvailableReceiptQty() {
        Shortage complete = shortage(10, "Ordered", 5, 5, LocalDateTime.of(2026, 3, 19, 9, 0));
        Shortage open = shortage(11, "Partially Fulfilled", 6, 2, LocalDateTime.of(2026, 3, 19, 10, 0));

        List<ShortageDAO.FulfillmentStep> plan = ShortageDAO.planFulfillment(List.of(complete, open), 2);

        assertEquals(1, plan.size());
        assertEquals(11, plan.get(0).shortageId());
        assertEquals(2, plan.get(0).allocatedQty());
        assertEquals(4, plan.get(0).newFulfilledQty());
        assertEquals("Partially Fulfilled", plan.get(0).newStatus());
    }

    @Test
    void returnsEmptyPlanForInvalidReceiptQty() {
        Shortage shortage = shortage(20, "Ordered", 3, 0, LocalDateTime.now());

        assertTrue(ShortageDAO.planFulfillment(List.of(shortage), 0).isEmpty());
        assertTrue(ShortageDAO.planFulfillment(List.of(shortage), -1).isEmpty());
        assertTrue(ShortageDAO.planFulfillment(List.of(), 2).isEmpty());
    }

    private Shortage shortage(int id, String status, int requestedQty, int fulfilledQty, LocalDateTime createdAt) {
        Shortage shortage = new Shortage();
        shortage.setId(id);
        shortage.setStatus(status);
        shortage.setRequestedQty(requestedQty);
        shortage.setFulfilledQty(fulfilledQty);
        shortage.setCreatedAt(createdAt);
        return shortage;
    }
}
