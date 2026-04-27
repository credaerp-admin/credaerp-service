package com.saitech.pos.util;

import java.util.concurrent.atomic.AtomicReference;

public final class PosWorkflowContext {

    private static final AtomicReference<Integer> PENDING_HELD_SALE_ID = new AtomicReference<>();

    private PosWorkflowContext() {
    }

    public static void queueHeldSaleResume(int heldSaleId) {
        if (heldSaleId > 0) {
            PENDING_HELD_SALE_ID.set(heldSaleId);
        }
    }

    public static Integer consumePendingHeldSaleId() {
        return PENDING_HELD_SALE_ID.getAndSet(null);
    }

    public static void clearPendingHeldSaleId() {
        PENDING_HELD_SALE_ID.set(null);
    }
}
