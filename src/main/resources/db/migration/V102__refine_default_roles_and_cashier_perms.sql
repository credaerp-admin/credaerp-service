-- V102: Refine Default Roles and Cashier Permissions
-- Retains only ADMIN, CASHIER, and MANAGER as system roles.
-- Reassigns any users assigned to PHARMACIST or STAFF to CASHIER, then removes those roles.
-- Updates CASHIER default permissions to include SALES, SALE_RETURN, and INVENTORY_VIEW.

DO $$
DECLARE
    t_id INTEGER;
    cashier_role_id INTEGER;
    pharm_role_id INTEGER;
    staff_role_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM role WHERE tenant_id IS NOT NULL LOOP
        -- Set tenant context for appsec trigger compliance
        PERFORM set_config('app.tenant_id', t_id::text, true);

        -- Ensure CASHIER role exists
        SELECT id INTO cashier_role_id FROM role WHERE name = 'CASHIER' AND tenant_id = t_id LIMIT 1;
        
        IF cashier_role_id IS NOT NULL THEN
            -- Reassign users from PHARMACIST / STAFF to CASHIER if any
            UPDATE app_user 
            SET role_id = cashier_role_id 
            WHERE tenant_id = t_id 
              AND role_id IN (SELECT id FROM role WHERE name IN ('PHARMACIST', 'STAFF') AND tenant_id = t_id);

            -- Remove permissions for deprecated roles
            DELETE FROM role_permissions 
            WHERE tenant_id = t_id 
              AND role_id IN (SELECT id FROM role WHERE name IN ('PHARMACIST', 'STAFF') AND tenant_id = t_id);

            -- Remove deprecated roles
            DELETE FROM role 
            WHERE tenant_id = t_id 
              AND name IN ('PHARMACIST', 'STAFF');

            -- Ensure only ADMIN, CASHIER, MANAGER are flagged as system roles
            UPDATE role SET is_system = true 
            WHERE tenant_id = t_id AND name IN ('ADMIN', 'CASHIER', 'MANAGER');

            -- Seed / ensure CASHIER permissions: SALES, SALE_RETURN, INVENTORY_VIEW
            INSERT INTO role_permissions (role_id, permission_key, tenant_id)
            VALUES 
                (cashier_role_id, 'SALES', t_id),
                (cashier_role_id, 'SALE_RETURN', t_id),
                (cashier_role_id, 'INVENTORY_VIEW', t_id)
            ON CONFLICT (role_id, permission_key, tenant_id) DO NOTHING;
        END IF;

    END LOOP;
END $$;
