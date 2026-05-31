-- =============================================================================
-- V45: Atomic Accounting Constraints and GL Posting Integrity
-- Ensures the database enforces the atomic accounting contract established
-- in the Java layer (GeneralLedgerService / SaleDAO / PurchaseDAO).
-- Fills the version gap between V44 (WAL/startup) and V46 (immutability).
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. gl_posting_failure — Persistent audit of transient GL failures
--    (replaces any in-memory retry queue with a durable record)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS gl_posting_failure (
    id              SERIAL PRIMARY KEY,
    tenant_id       INTEGER NOT NULL DEFAULT 1,
    source_module   VARCHAR(50)  NOT NULL,      -- 'sales_invoice', 'purchase_invoice', etc.
    source_id       INTEGER      NOT NULL,      -- FK to the triggering document
    voucher_type    VARCHAR(30),                -- 'SALE', 'PURCHASE', 'RCM', etc.
    error_message   TEXT,
    retry_count     SMALLINT DEFAULT 0,
    resolved        BOOLEAN DEFAULT FALSE,
    resolved_at     TIMESTAMP,
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_gl_failure_unresolved
    ON gl_posting_failure (tenant_id, resolved, created_at DESC)
    WHERE resolved = FALSE;

COMMENT ON TABLE gl_posting_failure IS
    'Durable audit log for GL posting failures. All entries must be resolved before day closure can proceed.';

-- -----------------------------------------------------------------------------
-- 2. GL Voucher Source Reference Integrity
--    Ensures every GL voucher can be traced back to a source document.
--    This prevents "orphan" GL vouchers with no operational document link.
-- -----------------------------------------------------------------------------

-- Add source_ref columns if they don't already exist (idempotent)
ALTER TABLE gl_voucher
    ADD COLUMN IF NOT EXISTS source_ref_type VARCHAR(30),  -- 'SALE', 'PURCHASE', 'RETURN', 'ADJUSTMENT'
    ADD COLUMN IF NOT EXISTS source_ref_id   INTEGER;      -- FK to the originating document ID

-- Index for reverse-lookup: find all GL vouchers for a given invoice
CREATE INDEX IF NOT EXISTS idx_gl_voucher_source_ref
    ON gl_voucher (tenant_id, source_ref_type, source_ref_id)
    WHERE source_ref_id IS NOT NULL;

COMMENT ON COLUMN gl_voucher.source_ref_type IS 'Document type that originated this voucher (SALE, PURCHASE, RETURN, STOCK_ADJ, DAY_CLOSURE, etc.)';
COMMENT ON COLUMN gl_voucher.source_ref_id   IS 'ID of the originating document in its respective table.';

-- -----------------------------------------------------------------------------
-- 3. Trial Balance Integrity Constraint on gl_voucher_line
--    PostgreSQL cannot enforce cross-row debit=credit sum constraints natively,
--    but we can prevent obviously invalid zero-amount lines.
-- -----------------------------------------------------------------------------
ALTER TABLE gl_voucher_line
    ADD CONSTRAINT chk_gl_line_nonzero
    CHECK (debit >= 0 AND credit >= 0 AND (debit > 0 OR credit > 0));

-- Prevent double-sided entries on a single line (debit XOR credit)
ALTER TABLE gl_voucher_line
    ADD CONSTRAINT chk_gl_line_debit_xor_credit
    CHECK (NOT (debit > 0 AND credit > 0));

COMMENT ON CONSTRAINT chk_gl_line_nonzero ON gl_voucher_line IS
    'Every GL line must carry a positive debit or credit. Zero-amount lines are forbidden.';
COMMENT ON CONSTRAINT chk_gl_line_debit_xor_credit ON gl_voucher_line IS
    'A single GL line cannot carry both a debit and a credit value simultaneously.';

-- -----------------------------------------------------------------------------
-- 4. gl_posting_failure Blocking View for Day Closure
--    Day closure service can query this view to block closure when
--    unresolved GL failures exist for the current day.
-- -----------------------------------------------------------------------------
CREATE OR REPLACE VIEW v_unresolved_gl_failures AS
SELECT
    gf.id,
    gf.tenant_id,
    gf.source_module,
    gf.source_id,
    gf.voucher_type,
    gf.error_message,
    gf.retry_count,
    gf.created_at
FROM gl_posting_failure gf
WHERE gf.resolved = FALSE
ORDER BY gf.created_at DESC;

COMMENT ON VIEW v_unresolved_gl_failures IS
    'Live view of all unresolved GL posting failures. Used by DayClosureDAO to block closure when accounting drift exists.';

-- -----------------------------------------------------------------------------
-- 5. fn_block_closure_with_gl_failures
--    DB-level guard: prevents day_closure rows from transitioning to CLOSED
--    status while any unresolved GL failures exist for the same tenant.
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_block_closure_with_gl_failures()
RETURNS TRIGGER AS $$
DECLARE
    failure_count INTEGER;
BEGIN
    IF NEW.status = 'CLOSED' AND OLD.status = 'OPEN' THEN
        SELECT COUNT(*) INTO failure_count
        FROM gl_posting_failure
        WHERE tenant_id = NEW.tenant_id
          AND resolved = FALSE
          AND DATE(created_at) <= NEW.closure_date;

        IF failure_count > 0 THEN
            RAISE EXCEPTION
                'DAY_CLOSURE_BLOCKED [ErrorCode: GL_FAILURES_PENDING]: Cannot close day %. '
                '% unresolved GL posting failure(s) exist for this period. '
                'Resolve all failures in gl_posting_failure table before closing.',
                NEW.closure_date, failure_count;
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_block_closure_gl_failures ON day_closure;
CREATE TRIGGER trg_block_closure_gl_failures
    BEFORE UPDATE ON day_closure
    FOR EACH ROW EXECUTE FUNCTION fn_block_closure_with_gl_failures();

COMMENT ON TRIGGER trg_block_closure_gl_failures ON day_closure IS
    'Blocks day closure if any unresolved GL posting failures exist for the period. '
    'Enforces zero-tolerance accounting drift at DB level.';
