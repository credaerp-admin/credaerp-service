-- Complete the tenant hardening introduced by V53/V55 for tables added by
-- later migrations. Existing NULL tenant values remain in the legacy tenant.

DO $$
DECLARE
    tenant_table RECORD;
BEGIN
    FOR tenant_table IN
        SELECT n.nspname AS table_schema, c.relname AS table_name
        FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        JOIN pg_attribute a ON a.attrelid = c.oid
        WHERE n.nspname = 'public'
          AND c.relkind IN ('r', 'p')
          AND a.attname = 'tenant_id'
          AND a.attisdropped = FALSE
    LOOP
        EXECUTE format(
            'UPDATE %I.%I SET tenant_id = 1 WHERE tenant_id IS NULL',
            tenant_table.table_schema,
            tenant_table.table_name
        );
        EXECUTE format(
            'ALTER TABLE %I.%I ALTER COLUMN tenant_id DROP DEFAULT',
            tenant_table.table_schema,
            tenant_table.table_name
        );
        EXECUTE format(
            'ALTER TABLE %I.%I ALTER COLUMN tenant_id SET NOT NULL',
            tenant_table.table_schema,
            tenant_table.table_name
        );
        EXECUTE format(
            'ALTER TABLE %I.%I ENABLE ROW LEVEL SECURITY',
            tenant_table.table_schema,
            tenant_table.table_name
        );
        EXECUTE format(
            'ALTER TABLE %I.%I FORCE ROW LEVEL SECURITY',
            tenant_table.table_schema,
            tenant_table.table_name
        );
        EXECUTE format(
            'DROP POLICY IF EXISTS tenant_isolation ON %I.%I',
            tenant_table.table_schema,
            tenant_table.table_name
        );
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I.%I USING (tenant_id = appsec.current_tenant_id() OR appsec.rls_maintenance_allowed()) WITH CHECK (tenant_id = appsec.current_tenant_id() OR appsec.rls_maintenance_allowed())',
            tenant_table.table_schema,
            tenant_table.table_name
        );
        EXECUTE format(
            'DROP TRIGGER IF EXISTS trg_enforce_tenant_binding ON %I.%I',
            tenant_table.table_schema,
            tenant_table.table_name
        );
        EXECUTE format(
            'CREATE TRIGGER trg_enforce_tenant_binding BEFORE INSERT OR UPDATE ON %I.%I FOR EACH ROW EXECUTE FUNCTION appsec.enforce_tenant_binding()',
            tenant_table.table_schema,
            tenant_table.table_name
        );
    END LOOP;
END $$;
