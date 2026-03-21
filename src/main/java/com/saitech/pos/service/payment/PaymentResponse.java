package com.saitech.pos.service.payment;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class PaymentResponse {
    private boolean success;
    private String transactionId;
    private String terminalId;
    private String gatewayResponse; // Raw response
    private String message;
}
