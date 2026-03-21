package com.saitech.pos.util;

import com.saitech.pos.model.User;

import java.time.LocalDateTime;

/**
 * Session manager with timeout tracking, role-based access helpers,
 * and login event tracking.
 */
public class SessionManager {
    private static User currentUser;
    private static LocalDateTime loginTime;
    private static LocalDateTime lastActivityTime;
    private static String currentTenant; // for future multi-tenant

    public static void setCurrentUser(User user) {
        currentUser = user;
        loginTime = LocalDateTime.now();
        lastActivityTime = LocalDateTime.now();
        if (user != null) {
            TenantContext.setCurrentTenantId(user.getTenantId() > 0 ? user.getTenantId() : 1);
            currentTenant = String.valueOf(TenantContext.getCurrentTenantId());
        }
    }

    public static User getCurrentUser() {
        return currentUser;
    }

    public static boolean isLoggedIn() {
        if (currentUser == null) return false;
        // Check session timeout
        if (isSessionExpired()) {
            logout();
            return false;
        }
        return true;
    }

    /**
     * Check if session has expired based on configured timeout
     */
    public static boolean isSessionExpired() {
        if (lastActivityTime == null) return true;
        long minutesIdle = java.time.Duration.between(lastActivityTime, LocalDateTime.now()).toMinutes();
        return minutesIdle >= Constants.SESSION_TIMEOUT_MINUTES;
    }

    /**
     * Update last activity time (call on any user interaction)
     */
    public static void touchSession() {
        if (currentUser != null) {
            lastActivityTime = LocalDateTime.now();
        }
    }

    /**
     * Get login time
     */
    public static LocalDateTime getLoginTime() {
        return loginTime;
    }

    /**
     * Get minutes since last activity
     */
    public static long getIdleMinutes() {
        if (lastActivityTime == null) return 0;
        return java.time.Duration.between(lastActivityTime, LocalDateTime.now()).toMinutes();
    }

    // ===== ROLE CHECKS =====

    public static boolean isAdmin() {
        return "ADMIN".equals(normalizeRole());
    }

    public static boolean isManager() {
        String role = normalizeRole();
        return "ADMIN".equals(role) || "MANAGER".equals(role);
    }

    public static boolean isPharmacist() {
        String role = normalizeRole();
        return "ADMIN".equals(role) || "MANAGER".equals(role) || "PHARMACIST".equals(role);
    }

    public static boolean isCashier() {
        return "CASHIER".equals(normalizeRole());
    }

    /**
     * Check if user has access to a specific feature
     */
    public static boolean hasAccess(String feature) {
        if (currentUser == null) return false;
        String role = normalizeRole();
        if ("ADMIN".equals(role)) return true;

        switch (feature) {
            case "POS":
                return true; // All roles can access POS
            case "INVENTORY":
                return !"CASHIER".equals(role);
            case "PURCHASE":
                return "MANAGER".equals(role);
            case "REPORTS":
                return "MANAGER".equals(role);
            case "SETTINGS":
            case "USERS":
                return false; // Admin only
            default:
                return false;
        }
    }

    public static void logout() {
        currentUser = null;
        loginTime = null;
        lastActivityTime = null;
        currentTenant = null;
        TenantContext.clear();
    }

    private static String normalizeRole() {
        return currentUser != null && currentUser.getRole() != null
                ? currentUser.getRole().trim().toUpperCase()
                : "";
    }
}
