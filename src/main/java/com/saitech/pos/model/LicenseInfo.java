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
    private String licenseType; // TRIAL, STANDARD, PREMIUM
    private int maxUsers;
    private LocalDateTime lastValidatedAt;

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
     * Check if this is a trial license
     */
    public boolean isTrial() {
        return "TRIAL".equalsIgnoreCase(licenseType);
    }
}
