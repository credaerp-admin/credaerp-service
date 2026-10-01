package com.saitech.pos.event;

public record UpdateItemDiscountEvent(
        String barcode,
        java.math.BigDecimal discountPercent,
        String deviceId
) {}
