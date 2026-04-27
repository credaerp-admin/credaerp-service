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
     * The session-wide tenant ID (fallback for the UI thread).
     */
    private static volatile int sessionTenantId = 1;

    /**
     * The cached business profile for the current session.
     */
    private static volatile BusinessProfile sessionBusinessProfile;

    /**
     * Set the session-wide tenant ID (typically at login).
     */
    public static void setSessionTenantId(int tenantId) {
        sessionTenantId = tenantId > 0 ? tenantId : 1;
    }

    /**
     * Backward-compatible alias retained for older tests and utilities.
     */
    public static void setCurrentTenantId(int tenantId) {
        setSessionTenantId(tenantId);
    }

    /**
     * Get the current tenant ID.
     * Priorities: ScopedValue (High) > Session ID (Default)
     */
    public static int getCurrentTenantId() {
        return TENANT_ID.isBound() ? TENANT_ID.get() : sessionTenantId;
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
     * Clear the session context (call on logout).
     */
    public static void clear() {
        sessionTenantId = 1;
        sessionBusinessProfile = null;
    }
}
