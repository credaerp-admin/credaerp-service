package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Represents the business profile configuration for a CredaERP tenant.
 * Created during first-boot setup and drives feature visibility across the app.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BusinessProfile {
    private int id;
    private BusinessVertical vertical = BusinessVertical.GENERAL;
    private ProductProfile productProfile = ProductProfile.CREDERP;
    private String businessName = "CredaERP Store";
    private String tagline;
    private String iconEmoji = "🏪";
    private boolean active = true;
    private String createdAt;

    /**
     * Convenience: get the effective tagline (profile override or vertical default).
     */
    public String getEffectiveTagline() {
        return (tagline != null && !tagline.isBlank()) ? tagline : vertical.getTagline();
    }

    /**
     * Convenience: get the effective icon (profile override or vertical default).
     */
    public String getEffectiveIcon() {
        return (iconEmoji != null && !iconEmoji.isBlank()) ? iconEmoji
                : (productProfile != null ? productProfile.getIcon() : vertical.getIcon());
    }

    public String getEffectiveProductName() {
        return productProfile != null ? productProfile.getDisplayName() : ProductProfile.CREDERP.getDisplayName();
    }

    public String getEffectiveProductTagline() {
        return productProfile != null ? productProfile.getTagline() : vertical.getTagline();
    }
}
