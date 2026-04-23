package com.saitech.pos.model;

import java.util.Locale;

public enum LicensePlan {
    STARTER(1, "Starter"),
    GROWTH(2, "Growth"),
    PREMIUM(3, "Premium");

    private final int rank;
    private final String displayName;

    LicensePlan(int rank, String displayName) {
        this.rank = rank;
        this.displayName = displayName;
    }

    public int getRank() {
        return rank;
    }

    public String getDisplayName() {
        return displayName;
    }

    public boolean includes(LicensePlan other) {
        return other != null && this.rank >= other.rank;
    }

    public static LicensePlan fromLicenseType(String licenseType) {
        if (licenseType == null || licenseType.isBlank()) {
            return STARTER;
        }
        String normalized = licenseType.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "TRIAL", "BASIC", "STANDARD", "STARTER" -> STARTER;
            case "GROWTH", "PRO", "PROFESSIONAL" -> GROWTH;
            case "PREMIUM", "ULTIMATE", "ENTERPRISE" -> PREMIUM;
            default -> STARTER;
        };
    }
}
