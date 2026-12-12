package com.saitech.pos.util;

import com.saitech.pos.model.User;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Set;

/**
 * Session manager with timeout tracking, role-based access helpers,
 * and login event tracking.
 */
public class SessionManager {
    @Getter
    private static User currentUser;
    @Getter
    private static User liveUser;
    private static LocalDateTime loginTime;
    private static LocalDateTime lastActivityTime;
    private static LocalDateTime lastSessionCheckTime;
    @Getter
    private static boolean trainingMode;

    /**
     * Per-session permission cache loaded from {@code role_permissions} DB table at login.
     * Queried by {@link Permission#isAllowedFor(String)} to enable dynamic RBAC.
     * Null/empty means: fall back to static enum defaults (pre-V100 or during boot).
     */
    private static Set<String> sessionPermissions = Collections.emptySet();

    /** Called by {@link Permission#isAllowedFor(String)} — package-friendly accessor. */
    public static Set<String> getSessionPermissions() {
        return sessionPermissions;
    }

    public static void setCurrentUser(User user) {
        currentUser = copyUser(user);
        liveUser = copyUser(user);
        trainingMode = false;
        loginTime = LocalDateTime.now();
        lastActivityTime = LocalDateTime.now();
        lastSessionCheckTime = LocalDateTime.now();
        // Load per-role permissions from DB into session cache (enables dynamic RBAC)
        try {
            if (user != null && user.getRole() != null && user.getTenantId() > 0) {
                com.saitech.pos.dao.RoleDAO roleDAO = new com.saitech.pos.dao.RoleDAO();
                Set<String> perms = roleDAO.getPermissionsForRole(user.getRole(), user.getTenantId());
                sessionPermissions = perms.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(perms);
            } else {
                sessionPermissions = Collections.emptySet();
            }
        } catch (Exception e) {
            // On any DB failure, fall back to enum-hardcoded defaults gracefully
            sessionPermissions = Collections.emptySet();
            org.slf4j.LoggerFactory.getLogger(SessionManager.class)
                .warn("Could not load role permissions from DB for user={}; falling back to enum defaults",
                      user != null ? user.getUsername() : "null", e);
        }
    }

    public static int getBaseTenantId() {
        if (liveUser != null && liveUser.getTenantId() > 0) {
            return liveUser.getTenantId();
        }
        return TenantContext.getRequiredTenantId();
    }

    public static int getActiveTenantId() {
        if (currentUser != null && currentUser.getTenantId() > 0) {
            return currentUser.getTenantId();
        }
        return TenantContext.getCurrentTenantId();
    }

    public static void enableTrainingMode(User shadowUser) {
        if (shadowUser == null) {
            throw new IllegalArgumentException("Training user cannot be null");
        }
        currentUser = copyUser(shadowUser);
        trainingMode = true;
        lastActivityTime = LocalDateTime.now();
    }

    public static void disableTrainingMode() {
        if (liveUser == null) {
            throw new IllegalStateException("Cannot leave training mode without an authenticated live user");
        }
        currentUser = copyUser(liveUser);
        trainingMode = false;
        lastActivityTime = LocalDateTime.now();
    }

    /**
     * Returns the current session's User object (read-only snapshot), or null if not logged in.
     * Use this only for display/audit purposes — never modify the returned object.
     */
    public static User getCurrentUser() {
        return currentUser;
    }

    public static boolean isLoggedIn() {
        if (currentUser == null) return false;
        // Check session timeout
        if (isSessionExpired()) {
            logSessionTimeout();
            logout();
            return false;
        }

        // Security R-5: Session invalidation check (every 1 minute to avoid DB spam)
        if (lastSessionCheckTime == null || java.time.Duration.between(lastSessionCheckTime, LocalDateTime.now()).toMinutes() >= 1) {
            com.saitech.pos.dao.UserDAO userDAO = new com.saitech.pos.dao.UserDAO();
            User dbUser = userDAO.getUserById(currentUser.getId());
            if (dbUser == null || !dbUser.isActive() || dbUser.getSessionVersion() != currentUser.getSessionVersion()) {
                logSessionInvalidated();
                logout();
                return false;
            }
            lastSessionCheckTime = LocalDateTime.now();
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

    /**
     * Returns {@code true} for senior staff roles that have elevated access.
     * Recognises {@code ADMIN}, {@code MANAGER}, {@code PHARMACIST} (Pharmacy), and
     * {@code STAFF} (Retail / non-pharmacy) so all vertical types work correctly.
     */
    public static boolean isSeniorStaff() {
        String role = normalizeRole();
        return "ADMIN".equals(role) || "MANAGER".equals(role)
                || "PHARMACIST".equals(role) || "STAFF".equals(role);
    }

    /**
     * @deprecated Use {@link #isSeniorStaff()} which works for all verticals.
     *             Retained for backward compatibility with pharmacy-specific callers.
     */
    @Deprecated
    public static boolean isPharmacist() {
        return isSeniorStaff();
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

    /**
     * Granular permission check using the {@link Permission} enum.
     * Prefer this over {@link #hasAccess(String)} for all new code.
     */
    public static boolean hasPermission(Permission permission) {
        if (currentUser == null || permission == null) return false;
        return permission.isAllowedFor(normalizeRole());
    }

    public static void logout() {
        currentUser = null;
        liveUser = null;
        loginTime = null;
        lastActivityTime = null;
        lastSessionCheckTime = null;
        trainingMode = false;
        sessionPermissions = Collections.emptySet();
        TenantContext.clear();
    }


    private static User copyUser(User user) {
        if (user == null) {
            return null;
        }
        User copy = new User();
        copy.setId(user.getId());
        copy.setUsername(user.getUsername());
        copy.setPassword(null); // Security S1: Do not retain password hash in session memory
        copy.setFullName(user.getFullName());
        copy.setRole(user.getRole());
        copy.setActive(user.isActive());
        copy.setCreatedAt(user.getCreatedAt());
        copy.setTenantId(user.getTenantId());
        copy.setSessionVersion(user.getSessionVersion());
        return copy;
    }

    private static String normalizeRole() {
        return currentUser != null && currentUser.getRole() != null
                ? currentUser.getRole().trim().toUpperCase()
                : "";
    }

    private static void logSessionTimeout() {
        if (currentUser != null && TenantContext.getOptionalTenantId() != null) {
            try {
                new com.saitech.pos.dao.AuditDAO().log("app_user", currentUser.getId(), "LOGOUT", "Session expired due to inactivity");
            } catch (Throwable t) {
                // Ignore audit log failure during session timeout to prevent crash loops
            }
        }
    }

    private static void logSessionInvalidated() {
        if (currentUser != null && TenantContext.getOptionalTenantId() != null) {
            try {
                new com.saitech.pos.dao.AuditDAO().log("app_user", currentUser.getId(), "LOGOUT", "Session invalidated or user deactivated");
            } catch (Throwable t) {
                // Ignore audit log failure during session invalidation to prevent crash loops
            }
        }
    }
}
