-- V101: Dynamic Role Permissions
-- Adds role_permissions join table so admin can configure per-role access via UI.
-- Marks built-in system roles as is_system = true to prevent deletion.
-- Seeds defaults matching the current Permission.java enum hardcoded values.
--
-- NOTE: The enforce_tenant_binding() trigger (installed by V55) fires on
-- INSERT/UPDATE of any table with a tenant_id column, including both `role`
-- and `role_permissions`. Flyway runs migrations with no session user so
-- app.tenant_id is NULL by default. We must call set_config() per-tenant
-- before each DML block — exactly as V75, V87, V88, V92, V93 do.

-- ── 1. Add is_system flag to role table (DDL — trigger-free) ─────────────────
ALTER TABLE role ADD COLUMN IF NOT EXISTS is_system BOOLEAN NOT NULL DEFAULT false;

-- ── 2. Create role_permissions join table (DDL — trigger-free) ───────────────
CREATE TABLE IF NOT EXISTS role_permissions (
    id             SERIAL PRIMARY KEY,
    role_id        INTEGER NOT NULL REFERENCES role(id) ON DELETE CASCADE,
    permission_key VARCHAR(60) NOT NULL,
    tenant_id      INTEGER NOT NULL DEFAULT 1,
    UNIQUE (role_id, permission_key, tenant_id)
);

CREATE INDEX IF NOT EXISTS idx_role_permissions_role_tenant
    ON role_permissions(role_id, tenant_id);

-- ── 3. DML: iterate tenants, set context, then UPDATE + INSERT ───────────────
DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM role WHERE tenant_id IS NOT NULL LOOP

        -- Satisfy the enforce_tenant_binding() trigger for this tenant
        PERFORM set_config('app.tenant_id', t_id::text, true);

        -- Mark built-in system roles so they cannot be deleted via UI
        UPDATE role
            SET is_system = true
            WHERE name IN ('ADMIN', 'MANAGER', 'PHARMACIST', 'CASHIER', 'STAFF')
              AND tenant_id = t_id;

        -- ADMIN — all 25 permissions
        INSERT INTO role_permissions (role_id, permission_key, tenant_id)
        SELECT r.id, perm, t_id
        FROM role r
        CROSS JOIN (VALUES
            ('SALES'), ('DISCOUNT_OVERRIDE'), ('PRICE_OVERRIDE'),
            ('SALE_RETURN'), ('PURCHASE_RETURN'),
            ('PURCHASE'), ('PURCHASE_EDIT'),
            ('INVENTORY_VIEW'), ('STOCK_ADJUSTMENT'), ('EXPIRY_MANAGEMENT'),
            ('DAY_CLOSURE'), ('YEAR_END'), ('JOURNAL_VOUCHER'), ('CA_DASHBOARD'),
            ('GST_FILING'), ('E_INVOICE'),
            ('REPORTS_VIEW'), ('REPORTS_EXPORT'), ('BUSINESS_ASSISTANT'),
            ('CLINICAL_DATA'),
            ('MASTER_DATA_EDIT'),
            ('USER_MANAGEMENT'), ('ROLE_MANAGEMENT'), ('DATABASE_SETTINGS'),
            ('AUDIT_LOGS'), ('SUPPORT_DIAGNOSTICS'), ('SYSTEM_SETTINGS')
        ) AS perms(perm)
        WHERE r.name = 'ADMIN' AND r.tenant_id = t_id
        ON CONFLICT (role_id, permission_key, tenant_id) DO NOTHING;

        -- MANAGER — most permissions except year-end, user/role/db admin
        INSERT INTO role_permissions (role_id, permission_key, tenant_id)
        SELECT r.id, perm, t_id
        FROM role r
        CROSS JOIN (VALUES
            ('SALES'), ('DISCOUNT_OVERRIDE'), ('PRICE_OVERRIDE'),
            ('SALE_RETURN'), ('PURCHASE_RETURN'),
            ('PURCHASE'), ('PURCHASE_EDIT'),
            ('INVENTORY_VIEW'), ('STOCK_ADJUSTMENT'), ('EXPIRY_MANAGEMENT'),
            ('DAY_CLOSURE'), ('JOURNAL_VOUCHER'), ('CA_DASHBOARD'),
            ('GST_FILING'), ('E_INVOICE'),
            ('REPORTS_VIEW'), ('REPORTS_EXPORT'), ('BUSINESS_ASSISTANT'),
            ('CLINICAL_DATA'),
            ('MASTER_DATA_EDIT')
        ) AS perms(perm)
        WHERE r.name = 'MANAGER' AND r.tenant_id = t_id
        ON CONFLICT (role_id, permission_key, tenant_id) DO NOTHING;

        -- PHARMACIST — dispensing + inventory focused
        INSERT INTO role_permissions (role_id, permission_key, tenant_id)
        SELECT r.id, perm, t_id
        FROM role r
        CROSS JOIN (VALUES
            ('SALES'), ('SALE_RETURN'),
            ('INVENTORY_VIEW'), ('STOCK_ADJUSTMENT'), ('EXPIRY_MANAGEMENT'),
            ('BUSINESS_ASSISTANT'), ('CLINICAL_DATA'), ('MASTER_DATA_EDIT')
        ) AS perms(perm)
        WHERE r.name = 'PHARMACIST' AND r.tenant_id = t_id
        ON CONFLICT (role_id, permission_key, tenant_id) DO NOTHING;

        -- CASHIER — basic POS only
        INSERT INTO role_permissions (role_id, permission_key, tenant_id)
        SELECT r.id, perm, t_id
        FROM role r
        CROSS JOIN (VALUES
            ('SALES'), ('BUSINESS_ASSISTANT')
        ) AS perms(perm)
        WHERE r.name = 'CASHIER' AND r.tenant_id = t_id
        ON CONFLICT (role_id, permission_key, tenant_id) DO NOTHING;

        -- STAFF — same as CASHIER (legacy role)
        INSERT INTO role_permissions (role_id, permission_key, tenant_id)
        SELECT r.id, perm, t_id
        FROM role r
        CROSS JOIN (VALUES
            ('SALES'), ('BUSINESS_ASSISTANT')
        ) AS perms(perm)
        WHERE r.name = 'STAFF' AND r.tenant_id = t_id
        ON CONFLICT (role_id, permission_key, tenant_id) DO NOTHING;

    END LOOP;
END $$;
