package com.saitech.pos.model;

import java.util.Locale;

/** Customer-facing product identity layered over the shared business vertical. */
public enum ProductProfile {
    CREDERP("CredaERP", "CredaERP", "🏢", "credaerp_icon", "credaerp_logo.png", "One dependable workspace for Indian businesses", BusinessVertical.GENERAL),
    CREDARX("CredaRx", "CredaRx", "💊", "credarx_icon", "credarx_logo.png", "Pharmacy billing and inventory control for Indian medical stores", BusinessVertical.PHARMACY),
    CREDARetail("CredaRetail", "CredaRetail", "🛍️", "credaretail_icon", "credaretail_logo.png", "Fast billing and stock control for clothing stores", BusinessVertical.CLOTHING);

    private final String displayName;
    private final String shortName;
    private final String icon;
    private final String iconAsset;
    private final String logoResource;
    private final String tagline;
    private final BusinessVertical defaultVertical;

    ProductProfile(String displayName, String shortName, String icon, String iconAsset, String logoResource, String tagline, BusinessVertical defaultVertical) {
        this.displayName = displayName;
        this.shortName = shortName;
        this.icon = icon;
        this.iconAsset = iconAsset;
        this.logoResource = logoResource;
        this.tagline = tagline;
        this.defaultVertical = defaultVertical;
    }

    public String getDisplayName() { return displayName; }
    public String getShortName() { return shortName; }
    public String getIcon() { return icon; }
    public String getIconAsset() { return iconAsset; }
    public String getLogoResource() { return logoResource; }
    public String getTagline() { return tagline; }
    public BusinessVertical getDefaultVertical() { return defaultVertical; }

    @Override
    public String toString() { return displayName; }

    public static ProductProfile fromString(String value) {
        ProductProfile parsed = fromStringStrict(value);
        return parsed != null ? parsed : CREDERP;
    }

    /** Parse a product value without silently converting unknown values to CredaERP. */
    public static ProductProfile fromStringStrict(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim().replace("-", "").replace("_", "").toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "credarx" -> CREDARX;
            case "credaretail" -> CREDARetail;
            case "credaerp" -> CREDERP;
            default -> null;
        };
    }
}
