package com.saitech.pos.util;

import com.saitech.pos.model.BusinessProfile;

/**
 * Scoped tenant context for multi-tenant data isolation.
 * Uses ThreadLocal for background tasks. Enterprise/SaaS mode is fail-closed: 
 * code must bind a tenant through ThreadLocal, SessionManager, or an explicit session tenant.
 */
public class TenantContext {
    private static volatile Integer sessionTenantId;

    /**
     * The scoped value for the current tenant ID (used primarily by background threads).
     */
    public static final InheritableThreadLocal<Integer> TENANT_ID = new InheritableThreadLocal<>();

    /**
     * Get the current tenant ID.
     * Priorities: ThreadLocal > authenticated session > explicit test/bootstrap binding.
     * Missing tenant is a production isolation failure, so it throws instead of
     * silently falling back to tenant 1.
     */
    public static int getCurrentTenantId() {
        Integer tenantId = getOptionalTenantId();
        if (tenantId != null && tenantId > 0) {
            return tenantId;
        }
        throw new IllegalStateException("Tenant context is mandatory; no fallback tenant is allowed");
    }

    public static int getRequiredTenantId() {
        return getCurrentTenantId();
    }

    public static Integer getOptionalTenantId() {
        if (TENANT_ID.get() != null) {
            return TENANT_ID.get();
        }
        if (SessionManager.getCurrentUser() != null && SessionManager.getCurrentUser().getTenantId() > 0) {
            return SessionManager.getCurrentUser().getTenantId();
        }
        if (SessionManager.getLiveUser() != null && SessionManager.getLiveUser().getTenantId() > 0) {
            return SessionManager.getLiveUser().getTenantId();
        }
        return sessionTenantId;
    }

    /**
     * Get the SQL WHERE clause fragment for tenant filtering.
     */
    public static String getTenantFilter() {
        return " AND tenant_id = " + getCurrentTenantId();
    }

    /**
     * Get the SQL WHERE clause fragment for tenant filtering (as first condition).
     */
    public static String getTenantWhereClause() {
        return " WHERE tenant_id = " + getCurrentTenantId();
    }

    /**
     * The cached business profile for the current session.
     */
    private static volatile BusinessProfile sessionBusinessProfile;

    /**
     * Set the cached business profile for this session.
     */
    public static void setBusinessProfile(BusinessProfile profile) {
        sessionBusinessProfile = profile;
    }

    /**
     * Alias for setBusinessProfile.
     */
    public static void setCurrentProfile(BusinessProfile profile) {
        setBusinessProfile(profile);
    }

    /**
     * Get the cached business profile for this session.
     * Returns null if not yet initialized.
     */
    public static BusinessProfile getBusinessProfile() {
        return sessionBusinessProfile;
    }

    /**
     * Helper to run a task with a specific tenant context bound as a ScopedValue.
     */
    public static void runWithTenant(int tenantId, Runnable task) {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        Integer previous = TENANT_ID.get();
        try {
            TENANT_ID.set(tenantId);
            task.run();
        } finally {
            if (previous == null) {
                TENANT_ID.remove();
            } else {
                TENANT_ID.set(previous);
            }
        }
    }

    /**
     * Helper to run a supplier with a specific tenant context bound.
     */
    public static <T> T runWithTenant(int tenantId, java.util.function.Supplier<T> supplier) {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        Integer previous = TENANT_ID.get();
        try {
            TENANT_ID.set(tenantId);
            return supplier.get();
        } finally {
            if (previous == null) {
                TENANT_ID.remove();
            } else {
                TENANT_ID.set(previous);
            }
        }
    }

    /**
     * Helper to run a callable with a specific tenant context bound.
     */
    public static <T> T runWithTenantCallable(int tenantId, java.util.concurrent.Callable<T> callable) throws Exception {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        Integer previous = TENANT_ID.get();
        try {
            TENANT_ID.set(tenantId);
            return callable.call();
        } finally {
            if (previous == null) {
                TENANT_ID.remove();
            } else {
                TENANT_ID.set(previous);
            }
        }
    }

    /**
     * Set the current tenant ID for the session fallback.
     * Use {@link #runWithTenant(int, Runnable)} for request-scoped execution.
     */
    public static void setCurrentTenantId(int tenantId) {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        sessionTenantId = tenantId;

        com.saitech.pos.model.User existingUser = SessionManager.getCurrentUser();
        if (existingUser == null) {
            return;
        }

        com.saitech.pos.model.User user = new com.saitech.pos.model.User();
        user.setId(existingUser.getId());
        user.setUsername(existingUser.getUsername());
        user.setPassword(existingUser.getPassword());
        user.setFullName(existingUser.getFullName());
        user.setRole(existingUser.getRole());
        user.setActive(existingUser.isActive());
        user.setCreatedAt(existingUser.getCreatedAt());
        user.setTenantId(tenantId);
        SessionManager.setCurrentUser(user);
    }

    /** Changes the session fallback without replacing the authenticated user. */
    public static void setSessionTenantId(int tenantId) {
        if (tenantId <= 0) throw new IllegalArgumentException("tenantId must be positive");
        sessionTenantId = tenantId;
    }

    public static void bindConfiguredTenant() {
        setCurrentTenantId(Constants.APP_TENANT_ID);
    }

    /**
     * Clear the session context (call on logout).
     */
    public static void clear() {
        sessionBusinessProfile = null;
        sessionTenantId = null;
    }
}
