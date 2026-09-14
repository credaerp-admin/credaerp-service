-- Disable loyalty program by default
ALTER TABLE company_settings ALTER COLUMN loyalty_enabled SET DEFAULT false;

-- Disable for existing tenants (they can manually enable it)
DO $$ 
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM company_settings WHERE tenant_id IS NOT NULL LOOP
        PERFORM set_config('app.tenant_id', t_id::text, true);
        UPDATE company_settings SET loyalty_enabled = false WHERE tenant_id = t_id;
    END LOOP;
END $$;
