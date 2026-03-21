package com.saitech.pos.service.payment;

public interface PaymentService {
    /**
     * Initialize the payment on the hardware/gateway
     */
    PaymentResponse processPayment(PaymentRequest request);
    
    /**
     * Cancel the ongoing transaction
     */
    boolean cancelTransaction(String transactionId);
}
