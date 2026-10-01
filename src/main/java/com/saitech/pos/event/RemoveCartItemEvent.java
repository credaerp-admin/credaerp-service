package com.saitech.pos.event;

/** Published when a mobile scanner requests removing an item from the desktop cart by barcode. */
public record RemoveCartItemEvent(String barcode, String deviceId) {}
