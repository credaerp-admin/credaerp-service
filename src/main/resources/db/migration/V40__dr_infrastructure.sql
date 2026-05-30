-- =============================================================================
-- V40: Disaster Recovery Infrastructure
-- Adds three tables that underpin ArogyaPOS's DR capability:
--   1. backup_verification_log  — daily automated integrity probes
--   2. dr_checkpoint            — transactional recovery anchors after each
--                                 day closure and critical operation
--   3. recovery_audit_log       — tamper-evident record of every recovery action
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. backup_verification_log
--    Written by BackupVerificationService after each automated integrity probe.
--    Allows operations to answer: "Is our latest backup actually restoreable?"
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS backup_verification_log (
    id                  BIGSERIAL PRIMARY KEY,
    backup_history_id   INTEGER REFERENCES backup_history(id) ON DELETE SET NULL,
    backup_path         VARCHAR(500)  NOT NULL,
    verified_at         TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    verification_method VARCHAR(30)   NOT NULL DEFAULT 'PG_RESTORE_LIST',
    -- PASSED | FAILED | SKIPPED
    result              VARCHAR(10)   NOT NULL DEFAULT 'PASSED',
    file_size_bytes     BIGINT,
    -- SHA-256 hash of the backup file at time of verification
    file_checksum       VARCHAR(64),
    -- Number of objects enumerated by pg_restore --list
    object_count        INTEGER,
    duration_ms         INTEGER,
    error_detail        TEXT,
    tenant_id           INTEGER       NOT NULL DEFAULT 1
);

CREATE INDEX IF NOT EXISTS idx_bvl_tenant_verified
    ON backup_verification_log (tenant_id, verified_at DESC);

CREATE INDEX IF NOT EXISTS idx_bvl_result
    ON backup_verification_log (result, verified_at DESC);

COMMENT ON TABLE backup_verification_log IS
    'Daily automated integrity probes — confirms each backup can be listed/restored.';

-- -----------------------------------------------------------------------------
-- 2. dr_checkpoint
--    Written atomically inside every Day Closure and Year-End transaction.
--    Provides a named, verifiable anchor for PITR and manual recovery.
--    Structure mirrors the day_closure row so DR can re-derive financials.
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS dr_checkpoint (
    id                  BIGSERIAL PRIMARY KEY,
    checkpoint_type     VARCHAR(30)   NOT NULL,   -- DAY_CLOSURE | YEAR_END | MANUAL | POST_MIGRATION
    reference_id        INTEGER,                  -- day_closure.id or NULL for MANUAL
    closure_date        DATE,
    tenant_id           INTEGER       NOT NULL DEFAULT 1,
    -- Financial snapshot at this point
    sales_count         INTEGER       DEFAULT 0,
    sales_value         NUMERIC(14,2) DEFAULT 0,
    returns_count       INTEGER       DEFAULT 0,
    returns_value       NUMERIC(14,2) DEFAULT 0,
    total_tax           NUMERIC(14,2) DEFAULT 0,
    gross_profit        NUMERIC(14,2) DEFAULT 0,
    -- Inventory snapshot anchor
    total_inventory_value NUMERIC(14,2) DEFAULT 0,
    total_inventory_items INTEGER      DEFAULT 0,
    -- WAL position at time of checkpoint (pg_current_wal_lsn())
    wal_lsn             VARCHAR(30),
    -- SHA-256 of the serialised financial row — tamper detection
    integrity_hash      VARCHAR(64)   NOT NULL,
    created_at          TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by          INTEGER       REFERENCES app_user(id) ON DELETE SET NULL,
    notes               TEXT
);

CREATE INDEX IF NOT EXISTS idx_drcp_tenant_date
    ON dr_checkpoint (tenant_id, closure_date DESC);

CREATE INDEX IF NOT EXISTS idx_drcp_type_tenant
    ON dr_checkpoint (checkpoint_type, tenant_id, created_at DESC);

CREATE UNIQUE INDEX IF NOT EXISTS uq_drcp_dayclosure_tenant
    ON dr_checkpoint (reference_id, tenant_id)
    WHERE checkpoint_type = 'DAY_CLOSURE';

COMMENT ON TABLE dr_checkpoint IS
    'Transactional recovery anchors. Each Day Closure writes one row with financial digest + WAL LSN.';

-- -----------------------------------------------------------------------------
-- 3. recovery_audit_log
--    Append-only, tamper-evident log of every DR action taken.
--    Required for GST compliance (audit trail must survive database restoration).
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS recovery_audit_log (
    id              BIGSERIAL PRIMARY KEY,
    event_type      VARCHAR(50)  NOT NULL,  -- BACKUP_STARTED | RESTORE_COMPLETED | CORRUPTION_DETECTED | etc.
    severity        VARCHAR(10)  NOT NULL DEFAULT 'INFO',  -- INFO | WARN | CRITICAL
    actor           VARCHAR(100),           -- username or 'SYSTEM'
    tenant_id       INTEGER      NOT NULL DEFAULT 1,
    detail          TEXT,                  -- free-form human-readable description
    payload_json    JSONB,                 -- structured data (file path, checksums, timing, etc.)
    occurred_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Partial index for fast critical-event alerting dashboard
CREATE INDEX IF NOT EXISTS idx_ral_critical_events
    ON recovery_audit_log (tenant_id, occurred_at DESC)
    WHERE severity IN ('WARN', 'CRITICAL');

CREATE INDEX IF NOT EXISTS idx_ral_event_type
    ON recovery_audit_log (event_type, occurred_at DESC);

COMMENT ON TABLE recovery_audit_log IS
    'Append-only DR audit log. Survives restore (exported separately before restore begins).';

-- -----------------------------------------------------------------------------
-- 4. Harden backup_history with checksum and rotation columns
--    (Idempotent — uses ADD COLUMN IF NOT EXISTS via DO block)
-- -----------------------------------------------------------------------------
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_name = 'backup_history' AND column_name = 'file_checksum'
    ) THEN
        ALTER TABLE backup_history ADD COLUMN file_checksum  VARCHAR(64);
        ALTER TABLE backup_history ADD COLUMN verified_at    TIMESTAMP;
        ALTER TABLE backup_history ADD COLUMN retention_days INTEGER DEFAULT 30;
        ALTER TABLE backup_history ADD COLUMN is_encrypted   BOOLEAN DEFAULT FALSE;
        ALTER TABLE backup_history ADD COLUMN encryption_key_hint VARCHAR(100);
    END IF;
END $$;

-- Fast lookup for the rotation job: find all unverified SUCCESS backups
CREATE INDEX IF NOT EXISTS idx_bh_unverified
    ON backup_history (status, verified_at)
    WHERE status = 'SUCCESS' AND verified_at IS NULL;
