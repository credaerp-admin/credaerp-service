package com.saitech.pos.service.payment;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.dao.CompanySettingsDAO;

public class PaymentServiceFactory {
    private static final CompanySettingsDAO settingsDAO = new CompanySettingsDAO();

    public static PaymentService getPaymentService(String paymentMode) {
        CompanySettings settings = settingsDAO.getSettings();
        
        // Only Card/UPI can be integrated
        if (settings == null || !settings.isPedEnabled() || 
            (!"Card".equalsIgnoreCase(paymentMode) && !"UPI".equalsIgnoreCase(paymentMode))) {
            return new ManualPaymentService();
        }

        if ("PhonePe".equalsIgnoreCase(settings.getPedProvider())) {
            return new PhonePePaymentService();
        }

        // Fallback
        return new ManualPaymentService();
    }
}
