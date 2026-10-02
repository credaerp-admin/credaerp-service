package com.saitech.pos.event;

/** Sent when the mobile companion has acknowledged a generated invoice. */
public record MobileBillAcknowledgedEvent(String deviceId, String invoiceNo) {
}
