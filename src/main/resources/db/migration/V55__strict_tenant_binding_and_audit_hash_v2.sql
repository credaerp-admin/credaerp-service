-- =============================================================================
-- V55: Strict tenant binding and audit hash v2
--
-- Tenant safety:
--   * Removes legacy tenant_id DEFAULT 1 from every tenant-scoped table.
--   * Enforces non-null tenant ids at the database boundary.
--   * Requires INSERT/UPDATE tenant_id to match current_setting('app.tenant_id').
--
-- Forensic safety:
--   * Upgrades audit chain payload hashing to include row id, timestamp,
--     username, ip address, old/new JSON, and description.
--   * Keeps verification backward-compatible with v1 hashes already written.
-- =============================================================================

CREATE SCHEMA IF NOT EXISTS appsec;

ALTER TABLE audit_log ADD COLUMN IF NOT EXISTS hash_version INTEGER NOT NULL DEFAULT 1;
ALTER TABLE audit_log_archive ADD COLUMN IF NOT EXISTS previous_hash VARCHAR(64);
ALTER TABLE audit_log_archive ADD COLUMN IF NOT EXISTS current_hash VARCHAR(64);
ALTER TABLE audit_log_archive ADD COLUMN IF NOT EXISTS hash_version INTEGER NOT NULL DEFAULT 1;

DO $$
DECLARE
    tenant_table RECORD;
    constraint_name TEXT;
    legacy_single_tenant_id INTEGER := 1;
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
        EXECUTE format('UPDATE %I.%I SET tenant_id = %s WHERE tenant_id IS NULL',
                       tenant_table.table_schema, tenant_table.table_name, legacy_single_tenant_id);
        EXECUTE format('ALTER TABLE %I.%I ALTER COLUMN tenant_id DROP DEFAULT',
                       tenant_table.table_schema, tenant_table.table_name);

        constraint_name := substr(tenant_table.table_name, 1, 38) || '_tenant_id_required_chk';
        IF NOT EXISTS (
            SELECT 1
            FROM pg_constraint con
            JOIN pg_class tbl ON tbl.oid = con.conrelid
            JOIN pg_namespace ns ON ns.oid = tbl.relnamespace
            WHERE ns.nspname = tenant_table.table_schema
              AND tbl.relname = tenant_table.table_name
              AND con.conname = constraint_name
        ) THEN
            EXECUTE format('ALTER TABLE %I.%I ADD CONSTRAINT %I CHECK (tenant_id IS NOT NULL) NOT VALID',
                           tenant_table.table_schema, tenant_table.table_name, constraint_name);
        END IF;

        EXECUTE format('ALTER TABLE %I.%I VALIDATE CONSTRAINT %I',
                       tenant_table.table_schema, tenant_table.table_name, constraint_name);
    END LOOP;
END $$;

CREATE OR REPLACE FUNCTION appsec.enforce_tenant_binding()
RETURNS TRIGGER AS $$
DECLARE
    ctx INTEGER := appsec.current_tenant_id();
BEGIN
    IF appsec.rls_maintenance_allowed() THEN
        RETURN NEW;
    END IF;

    IF TG_OP = 'INSERT' THEN
        IF NEW.tenant_id IS NULL THEN
            RAISE EXCEPTION 'TENANT_BINDING_REQUIRED: %.% insert attempted without tenant_id',
                TG_TABLE_SCHEMA, TG_TABLE_NAME;
        END IF;
        IF ctx IS NULL THEN
            RAISE EXCEPTION 'TENANT_CONTEXT_REQUIRED: %.% insert requires app.tenant_id',
                TG_TABLE_SCHEMA, TG_TABLE_NAME;
        END IF;
        IF NEW.tenant_id <> ctx THEN
            RAISE EXCEPTION 'TENANT_MISMATCH: %.% insert tenant_id % does not match app.tenant_id %',
                TG_TABLE_SCHEMA, TG_TABLE_NAME, NEW.tenant_id, ctx;
        END IF;
        RETURN NEW;
    END IF;

    IF TG_OP = 'UPDATE' THEN
        IF NEW.tenant_id IS DISTINCT FROM OLD.tenant_id THEN
            RAISE EXCEPTION 'TENANT_IMMUTABLE: %.% tenant_id cannot be changed',
                TG_TABLE_SCHEMA, TG_TABLE_NAME;
        END IF;
        IF ctx IS NULL THEN
            RAISE EXCEPTION 'TENANT_CONTEXT_REQUIRED: %.% update requires app.tenant_id',
                TG_TABLE_SCHEMA, TG_TABLE_NAME;
        END IF;
        IF NEW.tenant_id <> ctx THEN
            RAISE EXCEPTION 'TENANT_MISMATCH: %.% update tenant_id % does not match app.tenant_id %',
                TG_TABLE_SCHEMA, TG_TABLE_NAME, NEW.tenant_id, ctx;
        END IF;
        RETURN NEW;
    END IF;

    RETURN COALESCE(NEW, OLD);
END;
$$ LANGUAGE plpgsql;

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
        EXECUTE format('DROP TRIGGER IF EXISTS trg_enforce_tenant_binding ON %I.%I',
                       tenant_table.table_schema, tenant_table.table_name);
        EXECUTE format(
            'CREATE TRIGGER trg_enforce_tenant_binding BEFORE INSERT OR UPDATE ON %I.%I FOR EACH ROW EXECUTE FUNCTION appsec.enforce_tenant_binding()',
            tenant_table.table_schema, tenant_table.table_name);
    END LOOP;
END $$;

CREATE OR REPLACE FUNCTION fn_audit_payload_v2(
    p_id BIGINT,
    p_tenant_id INTEGER,
    p_created_at TIMESTAMP,
    p_user_id INTEGER,
    p_username TEXT,
    p_ip_address TEXT,
    p_action TEXT,
    p_table_name TEXT,
    p_record_id INTEGER,
    p_old_values JSONB,
    p_new_values JSONB,
    p_description TEXT,
    p_previous_hash TEXT
)
RETURNS TEXT AS $$
BEGIN
    RETURN jsonb_build_object(
        'version', 2,
        'id', p_id,
        'tenant_id', p_tenant_id,
        'created_at', p_created_at,
        'user_id', p_user_id,
        'username', p_username,
        'ip_address', p_ip_address,
        'action', p_action,
        'table_name', p_table_name,
        'record_id', p_record_id,
        'old_values', p_old_values,
        'new_values', p_new_values,
        'description', p_description,
        'previous_hash', p_previous_hash
    )::TEXT;
END;
$$ LANGUAGE plpgsql IMMUTABLE;

CREATE OR REPLACE FUNCTION fn_audit_log_hash_chain()
RETURNS TRIGGER AS $$
DECLARE
    state_hash VARCHAR(64);
    state_count BIGINT;
    payload TEXT;
BEGIN
    PERFORM pg_advisory_xact_lock(771100, NEW.tenant_id);

    INSERT INTO audit_chain_state (tenant_id)
    VALUES (NEW.tenant_id)
    ON CONFLICT (tenant_id) DO NOTHING;

    SELECT terminal_hash, row_count
      INTO state_hash, state_count
      FROM audit_chain_state
     WHERE tenant_id = NEW.tenant_id
     FOR UPDATE;

    NEW.hash_version := 2;
    NEW.previous_hash := COALESCE(state_hash, encode(digest('GENESIS', 'sha256'), 'hex'));
    payload := fn_audit_payload_v2(
        NEW.id,
        NEW.tenant_id,
        NEW.created_at,
        NEW.user_id,
        NEW.username,
        NEW.ip_address,
        NEW.action,
        NEW.table_name,
        NEW.record_id,
        NEW.old_values,
        NEW.new_values,
        NEW.description,
        NEW.previous_hash
    );
    NEW.current_hash := encode(digest(payload, 'sha256'), 'hex');

    UPDATE audit_chain_state
       SET last_audit_id = NEW.id,
           row_count = state_count + 1,
           terminal_hash = NEW.current_hash,
           updated_at = CURRENT_TIMESTAMP
     WHERE tenant_id = NEW.tenant_id;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_audit_log_hash ON audit_log;
CREATE TRIGGER trg_audit_log_hash
    BEFORE INSERT ON audit_log
    FOR EACH ROW
    EXECUTE FUNCTION fn_audit_log_hash_chain();

CREATE OR REPLACE FUNCTION fn_verify_audit_chain_state(p_tenant_id INTEGER)
RETURNS TABLE(issue TEXT, row_id BIGINT, expected_hash VARCHAR(64), actual_hash VARCHAR(64)) AS $$
DECLARE
    r RECORD;
    last_hash VARCHAR(64) := encode(digest('GENESIS', 'sha256'), 'hex');
    calculated VARCHAR(64);
BEGIN
    FOR r IN
        SELECT id, tenant_id, COALESCE(hash_version, 1) AS hash_version,
               created_at, user_id, username, ip_address, action, table_name,
               record_id, old_values, new_values, description, previous_hash, current_hash
          FROM audit_log
         WHERE tenant_id = p_tenant_id
         ORDER BY id
    LOOP
        IF r.hash_version >= 2 THEN
            calculated := encode(digest(fn_audit_payload_v2(
                r.id, r.tenant_id, r.created_at, r.user_id, r.username, r.ip_address,
                r.action, r.table_name, r.record_id, r.old_values, r.new_values,
                r.description, r.previous_hash
            ), 'sha256'), 'hex');
        ELSE
            calculated := encode(digest(CONCAT(r.tenant_id, '|', r.user_id, '|', r.action, '|',
                                               r.table_name, '|', r.record_id, '|', r.previous_hash),
                                        'sha256'), 'hex');
        END IF;

        IF r.previous_hash IS DISTINCT FROM last_hash THEN
            issue := 'BROKEN_PREVIOUS_HASH';
            row_id := r.id;
            expected_hash := last_hash;
            actual_hash := r.previous_hash;
            RETURN NEXT;
        END IF;
        IF r.current_hash IS DISTINCT FROM calculated THEN
            issue := 'ROW_HASH_MISMATCH';
            row_id := r.id;
            expected_hash := calculated;
            actual_hash := r.current_hash;
            RETURN NEXT;
        END IF;
        last_hash := r.current_hash;
    END LOOP;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_verify_audit_chain_enterprise(p_tenant_id INTEGER)
RETURNS TABLE(
    source_table TEXT,
    row_id BIGINT,
    issue TEXT,
    expected_hash VARCHAR(64),
    actual_hash VARCHAR(64)
) AS $$
DECLARE
    r RECORD;
    last_hash VARCHAR(64) := encode(digest('GENESIS', 'sha256'), 'hex');
    calculated_hash VARCHAR(64);
BEGIN
    FOR r IN
        SELECT DISTINCT ON (id)
               id, tenant_id, COALESCE(hash_version, 1) AS hash_version, created_at,
               user_id, username, ip_address, action, table_name, record_id,
               old_values, new_values, description, previous_hash, current_hash, src
        FROM (
            SELECT id, tenant_id, hash_version, created_at, user_id, username, ip_address,
                   action, table_name, record_id, old_values, new_values, description,
                   previous_hash, current_hash, 'audit_log' AS src
              FROM audit_log
             WHERE tenant_id = p_tenant_id
            UNION ALL
            SELECT id, tenant_id, hash_version, created_at, user_id, username, ip_address,
                   action, table_name, record_id, old_values, new_values, description,
                   previous_hash, current_hash, 'audit_log_archive' AS src
              FROM audit_log_archive
             WHERE tenant_id = p_tenant_id
               AND current_hash IS NOT NULL
        ) u
        ORDER BY id, CASE WHEN src = 'audit_log' THEN 0 ELSE 1 END
    LOOP
        IF r.hash_version >= 2 THEN
            calculated_hash := encode(digest(fn_audit_payload_v2(
                r.id, r.tenant_id, r.created_at, r.user_id, r.username, r.ip_address,
                r.action, r.table_name, r.record_id, r.old_values, r.new_values,
                r.description, r.previous_hash
            ), 'sha256'), 'hex');
        ELSE
            calculated_hash := encode(digest(CONCAT(r.tenant_id, '|', r.user_id, '|', r.action, '|',
                                                    r.table_name, '|', r.record_id, '|', r.previous_hash), 'sha256'), 'hex');
        END IF;

        IF r.previous_hash IS DISTINCT FROM last_hash THEN
            source_table := r.src;
            row_id := r.id;
            issue := 'BROKEN_PREVIOUS_HASH';
            expected_hash := last_hash;
            actual_hash := r.previous_hash;
            RETURN NEXT;
        END IF;

        IF r.current_hash IS DISTINCT FROM calculated_hash THEN
            source_table := r.src;
            row_id := r.id;
            issue := 'ROW_HASH_MISMATCH';
            expected_hash := calculated_hash;
            actual_hash := r.current_hash;
            RETURN NEXT;
        END IF;

        last_hash := r.current_hash;
    END LOOP;
END;
$$ LANGUAGE plpgsql;
