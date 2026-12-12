package com.saitech.pos.event;

import java.math.BigDecimal;

public record UpdateAllDiscountsEvent(
        BigDecimal discountPercent,
        String deviceId
) {}
