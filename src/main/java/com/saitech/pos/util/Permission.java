package com.saitech.pos.util;

/**
 * Granular permission enum for role-based access control.
 *
 * Hierarchy (each role inherits all permissions of roles below it):
 *   ADMIN > MANAGER > PHARMACIST > CASHIER/STAFF
 *
 * Usage:
 *   AuthorizationService.requirePermission(Permission.YEAR_END, rootPane);
 *   SessionManager.hasPermission(Permission.STOCK_ADJUSTMENT);
 */
public enum Permission {

    // ─── Sales ─────────────────────────────────────────────────
    /** Basic POS sale creation — all roles */
    SALES("CASHIER", "STAFF", "PHARMACIST", "MANAGER", "ADMIN"),
    /** Applying a non-standard discount override on a sale */
    DISCOUNT_OVERRIDE("MANAGER", "ADMIN"),
    /** Overriding the listed sale price on an item */
    PRICE_OVERRIDE("MANAGER", "ADMIN"),

    // ─── Returns ───────────────────────────────────────────────
    /** Processing a sale return / credit note */
    SALE_RETURN("CASHIER", "PHARMACIST", "MANAGER", "ADMIN"),
    /** Processing a purchase return to vendor */
    PURCHASE_RETURN("MANAGER", "ADMIN"),

    // ─── Procurement ───────────────────────────────────────────
    /** Viewing or creating new purchase orders / invoices */
    PURCHASE("MANAGER", "ADMIN"),
    /** Editing an already-saved purchase invoice */
    PURCHASE_EDIT("MANAGER", "ADMIN"),

    // ─── Inventory ─────────────────────────────────────────────
    /** Viewing and browsing the inventory screen */
    INVENTORY_VIEW("CASHIER", "PHARMACIST", "MANAGER", "ADMIN"),
    /** Making manual stock adjustments */
    STOCK_ADJUSTMENT("PHARMACIST", "MANAGER", "ADMIN"),
    /** Expiry write-off and expiry return workflows */
    EXPIRY_MANAGEMENT("PHARMACIST", "MANAGER", "ADMIN"),

    // ─── Finance ────────────────────────────────────────────────
    /** Day closure / shift management */
    DAY_CLOSURE("MANAGER", "ADMIN"),
    /** Year-end financial archival — irreversible, admin only */
    YEAR_END("ADMIN"),
    /** Journal voucher creation */
    JOURNAL_VOUCHER("MANAGER", "ADMIN"),
    /** CA Dashboard access */
    CA_DASHBOARD("MANAGER", "ADMIN"),

    // ─── GST / Compliance ───────────────────────────────────────
    /** GST filing and return generation */
    GST_FILING("MANAGER", "ADMIN"),
    /** E-Invoice (IRN) management */
    E_INVOICE("MANAGER", "ADMIN"),

    // ─── Reports ────────────────────────────────────────────────
    /** Viewing reports */
    REPORTS_VIEW("MANAGER", "ADMIN"),
    /** Read-only natural-language business assistant */
    BUSINESS_ASSISTANT("CASHIER", "STAFF", "PHARMACIST", "MANAGER", "ADMIN"),
    /** Exporting reports to PDF / Excel */
    REPORTS_EXPORT("MANAGER", "ADMIN"),

    // ─── Clinical / Schedule-X ──────────────────────────────────
    /** Clinical records and prescription data */
    CLINICAL_DATA("PHARMACIST", "MANAGER", "ADMIN"),

    // ─── Master Data ────────────────────────────────────────────
    /** Editing masters: items, categories, vendors, customers */
    MASTER_DATA_EDIT("PHARMACIST", "MANAGER", "ADMIN"),
    /** Managing promotional schemes and offers */
    PROMOTIONS_MANAGE("MANAGER", "ADMIN"),

    // ─── Administration ─────────────────────────────────────────
    /** User account creation, role assignment, password resets */
    USER_MANAGEMENT("ADMIN"),
    /** Creating, editing and configuring per-role permission sets */
    ROLE_MANAGEMENT("ADMIN"),
    /** Database settings, backup, and restore */
    DATABASE_SETTINGS("ADMIN"),
    /** Viewing the audit log */
    AUDIT_LOGS("ADMIN"),
    /** Support diagnostics and health checks */
    SUPPORT_DIAGNOSTICS("ADMIN"),
    /** System settings launcher, including printer and loyalty configuration */
    SYSTEM_SETTINGS("ADMIN");

    private final java.util.Set<String> allowedRoles;

    Permission(String... roles) {
        this.allowedRoles = new java.util.HashSet<>(java.util.Arrays.asList(roles));
    }

    /**
     * Returns true if the given role name has this permission.
     *
     * <p>Resolution order:
     * <ol>
     *   <li>If {@link SessionManager} has a live session permission cache (populated from
     *       {@code role_permissions} DB table at login), use that — enables fully dynamic RBAC.</li>
     *   <li>Otherwise fall back to the hardcoded {@code allowedRoles} set in this enum constant,
     *       which mirrors the original static behaviour (safe fallback, used during first-boot
     *       before the DB migration has run or when SessionManager is not yet initialised).</li>
     * </ol>
     */
    public boolean isAllowedFor(String role) {
        if (role == null) return false;
        // Prefer live DB-backed session cache if available
        java.util.Set<String> sessionPerms = SessionManager.getSessionPermissions();
        if (sessionPerms != null && !sessionPerms.isEmpty()) {
            return sessionPerms.contains(this.name());
        }
        // Static enum fallback
        return allowedRoles.contains(role.trim().toUpperCase());
    }

    /**
     * Human-readable name for use in denial messages.
     */
    public String displayName() {
        return name().replace("_", " ");
    }
}
