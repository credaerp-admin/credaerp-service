package com.saitech.pos.event;

public record UpdateItemQtyEvent(String barcode, int qty, String deviceId) {}
