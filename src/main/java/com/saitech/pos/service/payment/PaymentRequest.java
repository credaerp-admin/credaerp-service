package com.saitech.pos.service.payment;

import lombok.Builder;
import lombok.Data;
import java.math.BigDecimal;

@Data
@Builder
public class PaymentRequest {
    private String invoiceNo;
    private BigDecimal amount;
    private String paymentMode; // Card, UPI
    private String customerPhone;
    private String customerName;
}
