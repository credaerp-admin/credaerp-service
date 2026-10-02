package com.saitech.pos.event;

/** Sent when the mobile companion starts a print or share action. */
public record MobileBillActionEvent(String deviceId, String invoiceNo, String action) {
}
