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
        return currentUser != null && "ADMIN".equalsIgnoreCase(currentUser.getRole());
    }

    public static boolean isManager() {
        return currentUser != null && ("ADMIN".equalsIgnoreCase(currentUser.getRole()) || "MANAGER".equalsIgnoreCase(currentUser.getRole()));
    }

    public static boolean isPharmacist() {
        return currentUser != null &&
                ("ADMIN".equalsIgnoreCase(currentUser.getRole()) || "MANAGER".equalsIgnoreCase(currentUser.getRole())
                        || "PHARMACIST".equalsIgnoreCase(currentUser.getRole()));
    }

    public static boolean isCashier() {
        return currentUser != null && "CASHIER".equals(currentUser.getRole());
    }

    /**
     * Check if user has access to a specific feature
     */
    public static boolean hasAccess(String feature) {
        if (currentUser == null) return false;
        String role = currentUser.getRole();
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
    }
}