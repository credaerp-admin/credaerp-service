package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SalePayment {
    private String paymentMode;
    private BigDecimal amount;
    private String transactionId;
    private String terminalId;
    private String paymentResponse;
}
