package com.saitech.pos.event;

/** Published when a mobile scanner requests the desktop cart to be cleared. */
public record ClearCartEvent(String deviceId) {}
