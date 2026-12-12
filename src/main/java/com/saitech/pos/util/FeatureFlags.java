package com.saitech.pos.util;

import com.saitech.pos.model.BusinessProfile;
import com.saitech.pos.model.BusinessCapabilities;
import com.saitech.pos.model.BusinessVertical;
import com.saitech.pos.model.ProductProfile;

/**
 * Central feature toggle utility for the CredaERP multi-vertical POS platform.
 * All UI visibility checks and business logic guards should go through this class.
 *
 * <p>Initialized once at app startup from the tenant's {@link BusinessProfile}.
 * Defaults to {@link BusinessVertical#PHARMACY} for backward compatibility with
 * existing CredaERP deployments.
 */
public final class FeatureFlags {

    private static volatile BusinessVertical vertical = BusinessVertical.PHARMACY;
    private static volatile ProductProfile productProfile = ProductProfile.CREDERP;

    private FeatureFlags() {}

    /**
     * Initialize feature flags from the loaded business profile.
     * Must be called once during app startup (in App.java or DatabaseInitializer).
     */
    public static void init(BusinessProfile profile) {
        if (profile != null && profile.getVertical() != null) {
            vertical = profile.getVertical();
        }
        if (profile != null && profile.getProductProfile() != null) {
            productProfile = profile.getProductProfile();
        }
        String packagedProduct = System.getProperty("creda.product");
        if (packagedProduct != null && !packagedProduct.isBlank()) {
            productProfile = ProductProfile.fromString(packagedProduct);
        }
        String packagedVertical = System.getProperty("creda.vertical");
        if (packagedVertical != null && !packagedVertical.isBlank()) {
            vertical = BusinessVertical.fromString(packagedVertical);
        }
    }

    /**
     * Initialize feature flags directly from a vertical (for testing or fallback).
     */
    public static void init(BusinessVertical v) {
        vertical = (v != null) ? v : BusinessVertical.PHARMACY;
    }

    /**
     * Initialize with an explicit fallback vertical when the profile may be null or broken.
     * Prevents silently defaulting to PHARMACY for non-pharmacy tenants when profile load fails.
     *
     * @param profile  the loaded business profile (may be null on first run or DB error)
     * @param fallback the vertical to use if the profile has no vertical set; use
     *                 {@link BusinessVertical#CLOTHING} for retail-first deployments
     */
    public static void initWithFallback(BusinessProfile profile, BusinessVertical fallback) {
        if (profile == null || profile.getVertical() == null) {
            BusinessVertical safe = (fallback != null) ? fallback : BusinessVertical.CLOTHING;
            org.slf4j.LoggerFactory.getLogger(FeatureFlags.class)
                    .warn("BusinessProfile not loaded or has no vertical — using fallback: {}", safe);
            vertical = safe;
        } else {
            init(profile);
        }
    }

    /** Get the active business vertical. */
    public static BusinessVertical getVertical() {
        return vertical;
    }

    public static BusinessCapabilities getCapabilities() {
        return vertical.getCapabilities();
    }

    // ─── Pharmacy-Specific Features ──────────────────────────────────

    /** Drug Schedule master (H, H1, X, G) — pharmacy only. */
    public static boolean isDrugScheduleEnabled() {
        return vertical.isDrugScheduleEnabled();
    }

    /** Doctor master and doctor field on invoices — pharmacy only. */
    public static boolean isDoctorEnabled() {
        return vertical.isDoctorEnabled();
    }

    /** Generic/salt composition tracking — pharmacy only. */
    public static boolean isGenericSaltEnabled() {
        return vertical.isGenericSaltEnabled();
    }

    /** Pre-loaded medicine catalog and auto-fill — pharmacy only. */
    public static boolean isMedicineCatalogEnabled() {
        return vertical.isMedicineCatalogEnabled();
    }

    /** Narcotics (Schedule X) and H1 dispensing registers — pharmacy only. */
    public static boolean isNarcoticsEnabled() {
        return vertical.isNarcoticsEnabled();
    }

    /** Clinical analytics (doctor performance) module — pharmacy only. */
    public static boolean isClinicalEnabled() {
        return vertical.isClinicalEnabled();
    }

    /** Prescription-required flag on items — pharmacy only. */
    public static boolean isPrescriptionEnabled() {
        return vertical.isPrescriptionEnabled();
    }

    // ─── Cross-Vertical Features ─────────────────────────────────────

    /** Batch/expiry tracking — mandatory for pharmacy & grocery, optional otherwise. */
    public static boolean isExpiryRequired() {
        return vertical.isExpiryRequired();
    }

    /** Batch tracking — mandatory for pharmacy & grocery. */
    public static boolean isBatchTrackingRequired() {
        return vertical.getCapabilities().requiresBatchTracking();
    }

    /** Size/color variant management — clothing & electronics. */
    public static boolean isVariantsEnabled() {
        return vertical.getCapabilities().supportsVariants();
    }

    /** Drug License and FSSAI numbers on invoices/settings — pharmacy & grocery. */
    public static boolean isDLFSSAIEnabled() {
        return vertical.isDLFSSAIEnabled();
    }

    /** Check if the current vertical is pharmacy. */
    public static boolean isPharmacy() {
        return vertical == BusinessVertical.PHARMACY;
    }

    /** Check if the current vertical is jewellery. */
    public static boolean isJewellery() {
        return vertical == BusinessVertical.JEWELLERY;
    }

    /** Check if the current vertical is a retail/fashion/general vertical. */
    public static boolean isRetail() {
        return vertical != BusinessVertical.PHARMACY;
    }

    /**
     * Whether the Cancel Invoice button and workflow should be available.
     * Returns {@code false} for Pharmacy (use Sales Return / Credit Note instead).
     */
    public static boolean isSaleInvoiceCancellationAllowed() {
        return vertical.isSaleInvoiceCancellationAllowed();
    }

    /** Get the appropriate term for customer/patient (e.g., 'Patient' or 'Customer'). */
    public static String getCustomerTerm() {
        return vertical.getCustomerTerm();
    }

    /** Get the appropriate term for an item (e.g., 'Medicine' or 'Item'). */
    public static String getItemTerm() {
        return vertical.getItemTerm();
    }

    /**
     * Get the customer-facing brand name for the active vertical.
     *
     * Older tenants were stored with the shared CREDERP profile even when
     * their vertical was Pharmacy. Keep those tenants on the correct
     * vertical branding until an explicit product profile is selected.
     */
    public static String getBrandName() {
        return getEffectiveProductProfile().getDisplayName();
    }

    public static ProductProfile getProductProfile() { return productProfile; }

    /** Resolve legacy/shared branding to the default product for the vertical. */
    public static ProductProfile getEffectiveProductProfile() {
        if (productProfile == null || productProfile == ProductProfile.CREDERP) {
            return vertical == BusinessVertical.PHARMACY
                    ? ProductProfile.CREDARX
                    : (productProfile == null ? ProductProfile.CREDERP : productProfile);
        }
        return productProfile;
    }

    public static String getProductTagline() { return getEffectiveProductProfile().getTagline(); }

    // ─── Work-in-Progress Features ─────────────────────────────────────

    /**
     * Integrated Payment (PED) terminal settings and checkout integration.
     * Set to {@code true} when the feature is ready for production use.
     */
    private static final boolean INTEGRATED_PAYMENT_ENABLED = false;

    public static boolean isIntegratedPaymentEnabled() {
        return INTEGRATED_PAYMENT_ENABLED;
    }
}
