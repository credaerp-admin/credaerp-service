package com.saitech.pos.event;

/**
 * Published on the EventBus when a paired mobile device requests checkout.
 *
 * @param deviceId     The paired device's unique ID
 * @param paymentMode  Requested payment mode ("Cash", "Card", "UPI", "Credit", "Credit Note")
 * @param creditNoteNo Optional applied Credit Note number
 */
public record CheckoutRequestEvent(
        String deviceId,
        String paymentMode,
        String customerPhone,
        String customerName,
        String doctorName,
        Double discountAmount,
        String creditNoteNo
) {
    public CheckoutRequestEvent(String deviceId, String paymentMode, String customerPhone,
                                String customerName, String doctorName, Double discountAmount) {
        this(deviceId, paymentMode, customerPhone, customerName, doctorName, discountAmount, null);
    }
}
