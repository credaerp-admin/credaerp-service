package com.saitech.pos.event;

/** Published when a paired mobile scanner supplies a barcode to the active item form. */
public record RemoteBarcodeInputEvent(String barcode, String deviceId) {}
