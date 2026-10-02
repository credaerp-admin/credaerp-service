package com.saitech.pos.event;

public record UpdateItemQtyEvent(String barcode, int qty, String deviceId, boolean totalUnits) {
    /** Backward-compatible constructor for callers sending package quantity. */
    public UpdateItemQtyEvent(String barcode, int qty, String deviceId) {
        this(barcode, qty, deviceId, false);
    }
}
