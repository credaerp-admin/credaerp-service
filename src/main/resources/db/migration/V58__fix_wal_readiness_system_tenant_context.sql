-- =============================================================================
-- V58: Fix log_wal_readiness() to supply system tenant context
--
-- Root cause:
--   V44 created log_wal_readiness() with an INSERT that relied on
--   tenant_id DEFAULT 1.  V55 dropped that DEFAULT and added the
--   enforce_tenant_binding() trigger, which requires app.tenant_id to be
--   set as a session/transaction variable before any INSERT on a
--   tenant-scoped table.  At application startup no user is logged in,
--   so app.tenant_id is NULL → trigger raised TENANT_CONTEXT_REQUIRED,
--   crashing DatabaseInitializer.assessLastShutdownHealth().
--
-- Fix:
--   Recreate log_wal_readiness() to:
--     1. Explicitly set app.tenant_id = '1' (transaction-local) via
--        set_config() before the INSERT.
--     2. Explicitly specify tenant_id = 1 in the INSERT column list.
--   This makes the function self-contained and startup-safe regardless
--   of the calling session's tenant state.
-- =============================================================================

CREATE OR REPLACE FUNCTION log_wal_readiness()
RETURNS BOOLEAN AS $$
DECLARE
    w_level   VARCHAR(30);
    a_mode    VARCHAR(10);
    a_command TEXT;
    is_ok     BOOLEAN;
BEGIN
    SHOW wal_level     INTO w_level;
    SHOW archive_mode  INTO a_mode;
    SHOW archive_command INTO a_command;

    is_ok := (a_mode = 'on' AND w_level IN ('replica', 'logical'));

    -- Set transaction-local tenant context so the enforce_tenant_binding
    -- trigger is satisfied. tenant_id = 1 is the single-tenant system default
    -- used for all infrastructure-level (non-user-scoped) records.
    PERFORM set_config('app.tenant_id', '1', true);

    INSERT INTO wal_readiness_status
        (tenant_id, wal_level, archive_mode, archive_command, is_ready, notes)
    VALUES
        (1, w_level, a_mode, a_command, is_ok,
         CASE WHEN is_ok
              THEN 'WAL archiving is configured correctly.'
              ELSE 'CRITICAL: WAL archiving is disabled or wal_level is insufficient. PITR is not possible.'
         END);

    RETURN is_ok;
END;
$$ LANGUAGE plpgsql;

COMMENT ON FUNCTION log_wal_readiness() IS
    'Checks WAL/archive settings and logs the result to wal_readiness_status. '
    'Sets app.tenant_id transaction-locally so it is safe to call during '
    'application startup before any user session is established.';
