package com.saitech.pos.service.payment;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.dao.CompanySettingsDAO;

public class PaymentServiceFactory {
    private static final CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    private static final PaymentService MANUAL_SERVICE = new ManualPaymentService();
    private static final PaymentService PHONEPE_SERVICE = new PhonePePaymentService();

    public static PaymentService getPaymentService(String paymentMode) {
        CompanySettings settings = settingsDAO.getSettings();

        if (settings == null || !settings.isPedEnabled() || !isIntegratedMode(paymentMode)) {
            return MANUAL_SERVICE;
        }

        if ("PhonePe".equalsIgnoreCase(settings.getPedProvider())) {
            return PHONEPE_SERVICE;
        }

        return MANUAL_SERVICE;
    }

    private static boolean isIntegratedMode(String paymentMode) {
        return "Card".equalsIgnoreCase(paymentMode) || "UPI".equalsIgnoreCase(paymentMode);
    }
}
