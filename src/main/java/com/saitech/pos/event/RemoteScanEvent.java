package com.saitech.pos.event;

/**
 * Published on the EventBus when a barcode scan arrives from a paired mobile scanner
 * over the LAN WebSocket connection.
 */
public record RemoteScanEvent(
        String barcode,
        int quantity,
        String deviceId,
        String batchNo
) {
    public RemoteScanEvent(String barcode, int quantity, String deviceId) {
        this(barcode, quantity, deviceId, null);
    }
}
