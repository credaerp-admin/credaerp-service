package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LicenseInfo {
    private int id;
    private String licenseKey;
    private String pharmacyName;
    private LocalDate activationDate;
    private LocalDate expiryDate;
    private String hardwareFingerprint;
    /** Product profile this signed license was issued for. */
    private ProductProfile productProfile;
    private String licenseType; // TRIAL, STANDARD, PREMIUM
    private int maxUsers;
    private LocalDateTime lastValidatedAt;
    private int lastNotifiedMilestone = -1;

    public LicensePlan getPlan() {
        return LicensePlan.fromLicenseType(licenseType);
    }

    public String getPlanDisplayName() {
        return getPlan().getDisplayName();
    }

    public boolean hasFeature(LicenseFeature feature) {
        if (feature == null) {
            return false;
        }
        return getPlan().includes(feature.getMinimumPlan());
    }

    /**
     * Check if the license is currently valid (not expired and fingerprint matches)
     */
    public boolean isValid(String currentFingerprint) {
        if (licenseKey == null || licenseKey.isEmpty()) return false;
        if (expiryDate == null) return false;
        if (expiryDate.isBefore(LocalDate.now())) return false;
        if (hardwareFingerprint != null && !hardwareFingerprint.equals(currentFingerprint)) return false;
        return true;
    }

    /**
     * Get days remaining until expiry
     */
    public long getDaysRemaining() {
        if (expiryDate == null) return 0;
        return java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), expiryDate);
    }

    /**
     * Check if license is expiring soon (within 30 days)
     */
    public boolean isExpiringSoon() {
        long days = getDaysRemaining();
        return days > 0 && days <= 30;
    }

    /**
     * Check if license has already expired
     */
    public boolean isExpired() {
        if (expiryDate == null) return true;
        return expiryDate.isBefore(LocalDate.now());
    }

    /**
     * Check if license expires today
     */
    public boolean isExpiresToday() {
        if (expiryDate == null) return false;
        return expiryDate.equals(LocalDate.now());
    }

    /**
     * Check if this is a trial license
     */
    public boolean isTrial() {
        return "TRIAL".equalsIgnoreCase(licenseType);
    }
}
