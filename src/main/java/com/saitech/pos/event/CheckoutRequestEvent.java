package com.saitech.pos.event;

/**
 * Published on the EventBus when a paired mobile device requests checkout.
 *
 * @param deviceId    The paired device's unique ID
 * @param paymentMode Requested payment mode ("Cash", "Card", "UPI")
 */
public record CheckoutRequestEvent(
        String deviceId,
        String paymentMode,
        String customerPhone,
        String customerName,
        String doctorName,
        Double discountAmount
) {}
