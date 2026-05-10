package com.saitech.pos.util;

import com.saitech.pos.model.BusinessProfile;

/**
 * Scoped tenant context for multi-tenant data isolation.
 * Uses Java 25 ScopedValue for superior performance and memory efficiency 
 * in background tasks, with a stable fallback for the main UI session.
 */
public class TenantContext {
    /**
     * The scoped value for the current tenant ID (used primarily by background threads).
     */
    public static final ScopedValue<Integer> TENANT_ID = ScopedValue.newInstance();

    /**
     * Get the current tenant ID.
     * Priorities: ScopedValue (High) > SessionManager (Default)
     */
    public static int getCurrentTenantId() {
        if (TENANT_ID.isBound()) {
            return TENANT_ID.get();
        }
        // Fallback to the globally authenticated session (non-recursive)
        return SessionManager.getBaseTenantId();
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
        ScopedValue.where(TENANT_ID, tenantId).run(task);
    }

    /**
     * Set the current tenant ID for the session.
     * @deprecated For testing purposes only. Use runWithTenant for production code.
     */
    @Deprecated
    public static void setCurrentTenantId(int tenantId) {
        com.saitech.pos.model.User user = new com.saitech.pos.model.User();
        user.setId(0);
        user.setUsername("TEST");
        user.setTenantId(tenantId);
        SessionManager.setCurrentUser(user);
    }

    /**
     * Clear the session context (call on logout).
     */
    public static void clear() {
        sessionBusinessProfile = null;
    }
}
