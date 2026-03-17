package com.saitech.pos.util;

/**
 * Thread-local tenant context for multi-tenant data isolation.
 * Each deployment defaults to tenant_id = 1.
 * Set at login time and read by all DAOs.
 */
public class TenantContext {
    private static final ThreadLocal<Integer> currentTenantId = ThreadLocal.withInitial(() -> 1);

    /**
     * Set the current tenant ID (typically at login or application startup)
     */
    public static void setCurrentTenantId(int tenantId) {
        currentTenantId.set(tenantId);
    }

    /**
     * Get the current tenant ID
     */
    public static int getCurrentTenantId() {
        return currentTenantId.get();
    }

    /**
     * Get the SQL WHERE clause fragment for tenant filtering.
     * Use this to append to queries: WHERE ... AND tenant_id = ?
     */
    public static String getTenantFilter() {
        return " AND tenant_id = " + getCurrentTenantId();
    }

    /**
     * Get the SQL WHERE clause fragment for tenant filtering (as first condition).
     * Use this when there's no preceding WHERE condition: WHERE tenant_id = ?
     */
    public static String getTenantWhereClause() {
        return " WHERE tenant_id = " + getCurrentTenantId();
    }

    /**
     * Clear the tenant context (call on logout)
     */
    public static void clear() {
        currentTenantId.remove();
    }
}
