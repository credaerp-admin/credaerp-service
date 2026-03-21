package com.saitech.pos.service.payment;

/**
 * Fallback service that just marks payment as success immediately.
 * Used for clients without PED hardware or for Cash payments.
 */
public class ManualPaymentService implements PaymentService {
    @Override
    public PaymentResponse processPayment(PaymentRequest request) {
        return PaymentResponse.builder()
                .success(true)
                .message("Manual payment recorded.")
                .build();
    }

    @Override
    public boolean cancelTransaction(String transactionId) {
        return true;
    }
}
