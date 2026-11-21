package com.saitech.pos.event;

/**
 * Published on the EventBus when a paired mobile device requests advance order creation.
 */
public record CreateAdvanceOrderRequestEvent(
        String deviceId,
        String customerName,
        String customerPhone,
        String doctorName,
        String prescriptionNo,
        String requiredByDate,
        Double advanceAmountPaid,
        String paymentMode,
        String notes,
        String itemsJson
) {}
