package com.saitech.pos.util;

import java.util.concurrent.atomic.AtomicReference;
import java.util.UUID;

public final class PosWorkflowContext {

    private static final AtomicReference<Integer> PENDING_HELD_SALE_ID = new AtomicReference<>();
    private static final AtomicReference<UUID> PENDING_ASSISTANT_REQUEST_ID = new AtomicReference<>();

    private PosWorkflowContext() {
    }

    public static void queueHeldSaleResume(int heldSaleId) {
        if (heldSaleId > 0) {
            PENDING_HELD_SALE_ID.set(heldSaleId);
        }
    }

    public static void queueAssistantRequest(UUID requestId) {
        if (requestId != null) PENDING_ASSISTANT_REQUEST_ID.set(requestId);
    }

    public static UUID consumeAssistantRequest() {
        return PENDING_ASSISTANT_REQUEST_ID.getAndSet(null);
    }

    public static Integer consumePendingHeldSaleId() {
        return PENDING_HELD_SALE_ID.getAndSet(null);
    }

    public static void clearPendingHeldSaleId() {
        PENDING_HELD_SALE_ID.set(null);
    }

    public static void clearAssistantRequest() {
        PENDING_ASSISTANT_REQUEST_ID.set(null);
    }
}
