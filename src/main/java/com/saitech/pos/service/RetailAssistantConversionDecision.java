package com.saitech.pos.service;

import com.saitech.pos.model.SalePayment;

import java.math.BigDecimal;
import java.util.List;

/** Owner-approved fields that a provisional assistant bill is not allowed to decide. */
public record RetailAssistantConversionDecision(
        int customerId,
        List<SalePayment> payments,
        BigDecimal cashReceived,
        BigDecimal changeDue,
        String notes
) {
    /** Resolve the customer from the assistant's name/mobile before invoicing. */
    public static final int AUTO_CUSTOMER_ID = -1;
}
