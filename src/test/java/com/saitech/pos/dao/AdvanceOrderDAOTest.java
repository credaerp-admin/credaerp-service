package com.saitech.pos.dao;

import com.saitech.pos.model.AdvanceOrder;
import com.saitech.pos.model.AdvanceOrderItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AdvanceOrderDAOTest {

    private final AdvanceOrderDAO advanceOrderDAO = new AdvanceOrderDAO();

    @Test
    void expandStatusFilterIncludesProcurementLifecycleStatuses() {
        assertEquals(
                List.of(
                        AdvanceOrderDAO.STATUS_PROCUREMENT_NEEDED,
                        AdvanceOrderDAO.STATUS_AWAITING_PROCUREMENT,
                        AdvanceOrderDAO.STATUS_PARTIALLY_READY
                ),
                AdvanceOrderDAO.expandStatusFilter("PROCUREMENT"));
    }

    @Test
    void expandStatusFilterIncludesPendingLifecycleStatuses() {
        assertEquals(
                List.of(
                        AdvanceOrderDAO.STATUS_PENDING,
                        AdvanceOrderDAO.STATUS_STOCK_AVAILABLE
                ),
                AdvanceOrderDAO.expandStatusFilter(AdvanceOrderDAO.STATUS_PENDING));
    }

    @Test
    void createAdvanceOrderRejectsItemWithoutCatalogReference() {
        AdvanceOrder order = new AdvanceOrder();
        AdvanceOrderItem item = new AdvanceOrderItem();
        item.setItemId(0);
        item.setQuantity(1);
        order.setItems(List.of(item));

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> advanceOrderDAO.createAdvanceOrder(order));

        assertEquals("Advance order items must reference an item from the medicine master.", error.getMessage());
    }

    @Test
    void createAdvanceOrderRejectsNonPositiveQuantity() {
        AdvanceOrder order = new AdvanceOrder();
        AdvanceOrderItem item = new AdvanceOrderItem();
        item.setItemId(7);
        item.setQuantity(0);
        order.setItems(List.of(item));

        IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class,
                () -> advanceOrderDAO.createAdvanceOrder(order));

        assertEquals("Advance order item quantity must be greater than zero.", error.getMessage());
    }
}
