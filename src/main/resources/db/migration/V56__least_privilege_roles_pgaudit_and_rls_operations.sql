-- =============================================================================
-- V56: Least-privilege roles, optional pgaudit, and RLS operations grants
--
-- This migration is intentionally non-destructive. It creates/grants standard
-- roles when the migration user has enough privilege and emits NOTICEs when DBA
-- bootstrap must perform role/extension work outside Flyway.
-- =============================================================================

DO $$
DECLARE
    role_name TEXT;
BEGIN
    FOREACH role_name IN ARRAY ARRAY[
        'arogyapos_owner',
        'arogyapos_app',
        'arogyapos_readonly',
        'arogyapos_audit',
        'arogyapos_rls_maintenance'
    ]
    LOOP
        IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
            EXECUTE format('CREATE ROLE %I NOLOGIN', role_name);
        END IF;
    END LOOP;
EXCEPTION
    WHEN insufficient_privilege THEN
        RAISE NOTICE 'Skipping role creation; create arogyapos_owner/app/readonly/audit/rls_maintenance in DBA bootstrap.';
END $$;

DO $$
BEGIN
    EXECUTE 'CREATE EXTENSION IF NOT EXISTS pgaudit';
EXCEPTION
    WHEN insufficient_privilege THEN
        RAISE NOTICE 'Skipping pgaudit extension creation; enable it in DBA bootstrap with shared_preload_libraries.';
    WHEN undefined_file THEN
        RAISE NOTICE 'pgaudit extension is not installed on this PostgreSQL server.';
    WHEN others THEN
        RAISE NOTICE 'Skipping pgaudit extension creation: %', SQLERRM;
END $$;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'arogyapos_app') THEN
        GRANT USAGE ON SCHEMA public, appsec TO arogyapos_app;
        GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO arogyapos_app;
        GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA public TO arogyapos_app;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'arogyapos_readonly') THEN
        GRANT USAGE ON SCHEMA public TO arogyapos_readonly;
        GRANT SELECT ON ALL TABLES IN SCHEMA public TO arogyapos_readonly;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'arogyapos_audit') THEN
        GRANT USAGE ON SCHEMA public, appsec TO arogyapos_audit;
        GRANT SELECT ON audit_log, audit_log_archive, forensic_chain_anchor,
            forensic_integrity_check, forensic_tamper_alert TO arogyapos_audit;
        GRANT INSERT ON audit_log, forensic_chain_anchor,
            forensic_integrity_check, forensic_tamper_alert TO arogyapos_audit;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'arogyapos_rls_maintenance') THEN
        GRANT USAGE ON SCHEMA public, appsec TO arogyapos_rls_maintenance;
        GRANT SELECT ON ALL TABLES IN SCHEMA public TO arogyapos_rls_maintenance;
    END IF;
EXCEPTION
    WHEN insufficient_privilege THEN
        RAISE NOTICE 'Skipping role grants; apply least-privilege grants in DBA bootstrap.';
END $$;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'arogyapos_app') THEN
        ALTER DEFAULT PRIVILEGES IN SCHEMA public
            GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO arogyapos_app;
        ALTER DEFAULT PRIVILEGES IN SCHEMA public
            GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO arogyapos_app;
    END IF;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'arogyapos_readonly') THEN
        ALTER DEFAULT PRIVILEGES IN SCHEMA public
            GRANT SELECT ON TABLES TO arogyapos_readonly;
    END IF;
EXCEPTION
    WHEN insufficient_privilege THEN
        RAISE NOTICE 'Skipping default privileges; apply them in DBA bootstrap.';
END $$;
