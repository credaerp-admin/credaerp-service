package com.saitech.pos.event;

/** Published when a paired mobile scanner supplies a barcode to procurement. */
public record ProcurementBarcodeInputEvent(String barcode, String deviceId) {}
