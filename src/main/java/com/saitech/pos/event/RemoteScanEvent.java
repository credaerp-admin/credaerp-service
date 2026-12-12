package com.saitech.pos.event;

/**
 * Published on the EventBus when a barcode scan arrives from a paired mobile scanner
 * over the LAN WebSocket connection.
 */
public record RemoteScanEvent(
        String barcode,
        int quantity,
        int looseQuantity,
        String deviceId,
        String batchNo,
        Integer variantId
) {
    /** Convenience constructor — no loose quantity, no batch, no variantId. */
    public RemoteScanEvent(String barcode, int quantity, String deviceId) {
        this(barcode, quantity, 0, deviceId, null, null);
    }

    /** Convenience constructor — no loose quantity, with batch, no variantId. */
    public RemoteScanEvent(String barcode, int quantity, String deviceId, String batchNo) {
        this(barcode, quantity, 0, deviceId, batchNo, null);
    }

    /** Convenience constructor with variantId. */
    public RemoteScanEvent(String barcode, int quantity, int looseQuantity, String deviceId, String batchNo) {
        this(barcode, quantity, looseQuantity, deviceId, batchNo, null);
    }
}
