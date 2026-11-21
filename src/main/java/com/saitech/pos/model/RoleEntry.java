package com.saitech.pos.model;

import java.util.HashSet;
import java.util.Set;

/**
 * Represents a role row from the {@code role} table, with its associated
 * permission keys loaded from {@code role_permissions}.
 *
 * <p>Used by {@link com.saitech.pos.dao.RoleDAO} and
 * {@link com.saitech.pos.controller.RoleManagementController}.
 */
public class RoleEntry {

    private int id;
    private String name;
    private String description;
    private boolean system;
    private int tenantId;
    private Set<String> permissions = new HashSet<>();

    public RoleEntry() {}

    public RoleEntry(int id, String name, String description, boolean system, int tenantId) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.system = system;
        this.tenantId = tenantId;
    }

    // ── Getters / Setters ─────────────────────────────────────────────────────

    public int getId()                     { return id; }
    public void setId(int id)              { this.id = id; }

    public String getName()                { return name; }
    public void setName(String name)       { this.name = name; }

    public String getDescription()                     { return description; }
    public void setDescription(String description)     { this.description = description; }

    public boolean isSystem()              { return system; }
    public void setSystem(boolean system)  { this.system = system; }

    public int getTenantId()               { return tenantId; }
    public void setTenantId(int tenantId)  { this.tenantId = tenantId; }

    public Set<String> getPermissions()                  { return permissions; }
    public void setPermissions(Set<String> permissions)  { this.permissions = permissions; }

    public boolean hasPermission(String permissionKey) {
        return permissions.contains(permissionKey);
    }

    /** Used by JavaFX ListView cell to display the role name. */
    @Override
    public String toString() {
        return name;
    }
}
