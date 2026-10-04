package com.saitech.pos.model;

public enum LicenseFeature {
    CORE_POS(LicensePlan.STARTER, "Core POS"),
    ADVANCE_ORDERS(LicensePlan.PREMIUM, "Advance Orders"),
    DAY_CLOSURE(LicensePlan.PREMIUM, "Day Closure"),
    ADVANCED_REPORTS(LicensePlan.GROWTH, "Advanced Reports"),
    SUPPORT_DIAGNOSTICS(LicensePlan.STARTER, "Support & Diagnostics"),
    CLINICAL_ANALYTICS(LicensePlan.PREMIUM, "Clinical Analytics"),
    STOCK_FORECASTING(LicensePlan.PREMIUM, "Stock Forecasting"),
    BUSINESS_ASSISTANT(LicensePlan.PREMIUM, "Business Assistant"),
    /** E-Invoicing (IRN generation) — only for GST-registered B2B clients above turnover threshold */
    E_INVOICE(LicensePlan.PREMIUM, "E-Invoicing (IRN)");

    private final LicensePlan minimumPlan;
    private final String displayName;

    LicenseFeature(LicensePlan minimumPlan, String displayName) {
        this.minimumPlan = minimumPlan;
        this.displayName = displayName;
    }

    public LicensePlan getMinimumPlan() {
        return minimumPlan;
    }

    public String getDisplayName() {
        return displayName;
    }
}
