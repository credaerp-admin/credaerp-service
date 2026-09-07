package com.saitech.pos.model;

/**
 * Defines the supported business verticals for the CredaERP platform.
 * Each vertical controls which features, fields, and modules are active.
 */
public enum BusinessVertical {
    PHARMACY("Pharmacy", "💊", "Your Trusted Health Partner",
            true, true, true, true, true,
            new BusinessCapabilities(false, true, true, false, false, false, false, false, false)),
    CLOTHING("Clothing & Fashion", "👗", "Style Meets Simplicity",
            false, false, false, false, false,
            new BusinessCapabilities(true, false, false, false, false, false, false, false, true)),
    GROCERY("Grocery & FMCG", "🛒", "Fresh. Fast. Organized.",
            false, true, false, true, false,
            new BusinessCapabilities(false, true, true, false, false, false, false, false, true)),
    COSMETICS("Cosmetics & Personal Care", "💄", "Beauty Retail, Simplified.",
            false, false, false, true, false,
            new BusinessCapabilities(false, true, true, false, false, false, false, false, true)),
    FOOTWEAR("Footwear & Accessories", "👟", "Size-led Retail That Moves Fast.",
            false, false, false, false, false,
            new BusinessCapabilities(true, false, false, false, false, false, false, false, true)),
    STATIONERY("Stationery & Bookstore", "📚", "Everyday Retail, Well Organized.",
            false, false, false, false, false,
            new BusinessCapabilities(false, false, false, false, false, false, false, false, true)),
    ELECTRONICS("Electronics", "📱", "Smart Retail, Smart Tech",
            false, false, false, false, false,
            new BusinessCapabilities(true, false, false, false, false, false, false, false, true)),
    HARDWARE("Hardware & Building", "🔧", "Build Better Business",
            false, false, false, false, false,
            new BusinessCapabilities(false, false, false, false, false, false, false, false, true)),
    JEWELLERY("Jewellery & Accessories", "💍", "Shining Retail Efficiency",
            false, false, false, false, false,
            new BusinessCapabilities(true, false, false, true, false, false, false, false, true)),
    WHOLESALE("Wholesale & Distribution", "🏢", "High-Volume Trade, Controlled.",
            false, false, false, false, false,
            new BusinessCapabilities(false, false, false, true, true, true, true, true, false)),
    GENERAL("General Retail", "🏪", "Your Complete POS Solution",
            false, false, false, false, false,
            new BusinessCapabilities(false, false, false, false, false, false, false, false, true));

    private final String displayName;
    private final String icon;
    private final String tagline;
    private final boolean drugScheduleEnabled;
    private final boolean expiryRequired;
    private final boolean doctorEnabled;
    private final boolean batchTrackingRequired;
    private final boolean narcoticsEnabled;
    private final BusinessCapabilities capabilities;

    BusinessVertical(String displayName, String icon, String tagline,
                     boolean drugScheduleEnabled, boolean expiryRequired,
                     boolean doctorEnabled, boolean batchTrackingRequired,
                     boolean narcoticsEnabled, BusinessCapabilities capabilities) {
        this.displayName = displayName;
        this.icon = icon;
        this.tagline = tagline;
        this.drugScheduleEnabled = drugScheduleEnabled;
        this.expiryRequired = expiryRequired;
        this.doctorEnabled = doctorEnabled;
        this.batchTrackingRequired = batchTrackingRequired;
        this.narcoticsEnabled = narcoticsEnabled;
        this.capabilities = capabilities;
    }

    public String getDisplayName() { return displayName; }
    public String getIcon() { return icon; }
    public String getTagline() { return tagline; }
    public boolean isDrugScheduleEnabled() { return drugScheduleEnabled; }
    public boolean isExpiryRequired() { return expiryRequired; }
    public boolean isDoctorEnabled() { return doctorEnabled; }
    public boolean isBatchTrackingRequired() { return batchTrackingRequired; }
    public boolean isNarcoticsEnabled() { return narcoticsEnabled; }
    public boolean isVariantsEnabled() { return capabilities.supportsVariants(); }
    public BusinessCapabilities getCapabilities() { return capabilities; }

    /**
     * Whether this vertical needs the pre-loaded medicine catalog and auto-fill utilities.
     */
    public boolean isMedicineCatalogEnabled() { return this == PHARMACY; }

    /**
     * Whether generic/salt composition tracking is relevant.
     */
    public boolean isGenericSaltEnabled() { return this == PHARMACY; }

    /**
     * Whether prescription-required flag is relevant on items.
     */
    public boolean isPrescriptionEnabled() { return this == PHARMACY; }

    /**
     * Whether clinical analytics (doctor performance) module is available.
     */
    public boolean isClinicalEnabled() { return this == PHARMACY; }

    /**
     * Whether Drug License (DL) and FSSAI numbers should be shown on invoices and settings.
     */
    public boolean isDLFSSAIEnabled() { return this == PHARMACY || this == GROCERY; }

    /**
     * Whether direct sale invoice cancellation is permitted for this vertical.
     * <p>
     * PHARMACY: Returns {@code false}. Indian drug regulations (CDSCO / State Drug
     * Controllers) require that dispensed medicine records be corrected via a proper
     * Sales Return or Credit Note workflow — not by hard-cancelling the invoice.
     * Drug registers (Schedule H, H1, X), batch FEFO stock, and GST compliance
     * all depend on an unbroken audit trail. Hard cancellation breaks this trail.
     * <p>
     * All other verticals: Returns {@code true} — standard retail cancellation is
     * permissible and the Cancel Invoice button is shown.
     */
    public boolean isSaleInvoiceCancellationAllowed() {
        return this != PHARMACY;
    }

    /**
     * Returns the appropriate term for the customer based on the vertical.
     * Pharmacy uses 'Patient', while others use 'Customer'.
     */
    public String getCustomerTerm() {
        return this == PHARMACY ? "Patient" : "Customer";
    }

    /**
     * Returns the appropriate term for an item based on the vertical.
     * Pharmacy uses 'Medicine', while others use 'Item'.
     */
    public String getItemTerm() {
        return this == PHARMACY ? "Medicine" : "Item";
    }

    /**
     * Safe parse with fallback to GENERAL.
     */
    public static BusinessVertical fromString(String value) {
        if (value == null || value.isBlank()) {
            return GENERAL;
        }
        try {
            return valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return GENERAL;
        }
    }
}
