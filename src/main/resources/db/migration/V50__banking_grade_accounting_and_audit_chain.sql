-- =============================================================================
-- V50: Banking-grade accounting and audit-chain hardening
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- -----------------------------------------------------------------------------
-- 1. Deferred posted-voucher balance enforcement
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_assert_gl_voucher_balanced()
RETURNS TRIGGER AS $$
DECLARE
    v_id INTEGER;
    t_id INTEGER;
    v_status TEXT;
    dr NUMERIC(18,4);
    cr NUMERIC(18,4);
BEGIN
    v_id := COALESCE(NEW.voucher_id, OLD.voucher_id);
    t_id := COALESCE(NEW.tenant_id, OLD.tenant_id);

    SELECT status
      INTO v_status
      FROM gl_voucher
     WHERE id = v_id
       AND tenant_id = t_id;

    IF v_status = 'POSTED' THEN
        SELECT COALESCE(SUM(debit), 0), COALESCE(SUM(credit), 0)
          INTO dr, cr
          FROM gl_voucher_line
         WHERE voucher_id = v_id
           AND tenant_id = t_id;

        IF ABS(dr - cr) > 0.0001 THEN
            RAISE EXCEPTION
                'UNBALANCED_POSTED_VOUCHER: voucher_id %, tenant %, debit %, credit %',
                v_id, t_id, dr, cr;
        END IF;
    END IF;

    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_assert_gl_voucher_balanced_line ON gl_voucher_line;
CREATE CONSTRAINT TRIGGER trg_assert_gl_voucher_balanced_line
    AFTER INSERT OR UPDATE OR DELETE ON gl_voucher_line
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    EXECUTE FUNCTION fn_assert_gl_voucher_balanced();

-- -----------------------------------------------------------------------------
-- 2. Immutable posted GL vouchers; corrections must be reversal journals
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_block_posted_gl_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION
            'POSTED_GL_DELETE_BLOCKED: posted accounting rows are append-only; use reversal vouchers';
    END IF;

    IF TG_TABLE_NAME = 'gl_voucher' AND OLD.status = 'POSTED' THEN
        IF OLD.voucher_date IS DISTINCT FROM NEW.voucher_date
           OR OLD.voucher_type IS DISTINCT FROM NEW.voucher_type
           OR OLD.source_module IS DISTINCT FROM NEW.source_module
           OR OLD.source_id IS DISTINCT FROM NEW.source_id
           OR OLD.reference_no IS DISTINCT FROM NEW.reference_no
           OR OLD.status IS DISTINCT FROM NEW.status THEN
            RAISE EXCEPTION
                'POSTED_GL_MUTATION_BLOCKED: posted voucher % is immutable; post a reversal/correction journal',
                OLD.id;
        END IF;
    END IF;

    IF TG_TABLE_NAME = 'gl_voucher_line' THEN
        IF OLD.account_id IS DISTINCT FROM NEW.account_id
           OR OLD.debit IS DISTINCT FROM NEW.debit
           OR OLD.credit IS DISTINCT FROM NEW.credit
           OR OLD.voucher_id IS DISTINCT FROM NEW.voucher_id
           OR OLD.line_no IS DISTINCT FROM NEW.line_no THEN
            RAISE EXCEPTION
                'POSTED_GL_LINE_MUTATION_BLOCKED: posted voucher line % is immutable; post a reversal/correction journal',
                OLD.id;
        END IF;
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_block_posted_gl_voucher_mutation ON gl_voucher;
CREATE TRIGGER trg_block_posted_gl_voucher_mutation
    BEFORE UPDATE OR DELETE ON gl_voucher
    FOR EACH ROW
    EXECUTE FUNCTION fn_block_posted_gl_mutation();

DROP TRIGGER IF EXISTS trg_block_posted_gl_line_mutation ON gl_voucher_line;
CREATE TRIGGER trg_block_posted_gl_line_mutation
    BEFORE UPDATE OR DELETE ON gl_voucher_line
    FOR EACH ROW
    EXECUTE FUNCTION fn_block_posted_gl_mutation();

-- -----------------------------------------------------------------------------
-- 3. Replace broad immutability trigger with table-specific ledger guards
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_block_customer_ledger_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE'
       OR OLD.customer_id IS DISTINCT FROM NEW.customer_id
       OR OLD.transaction_date IS DISTINCT FROM NEW.transaction_date
       OR OLD.transaction_type IS DISTINCT FROM NEW.transaction_type
       OR OLD.reference_id IS DISTINCT FROM NEW.reference_id
       OR OLD.reference_no IS DISTINCT FROM NEW.reference_no
       OR OLD.debit_amount IS DISTINCT FROM NEW.debit_amount
       OR OLD.credit_amount IS DISTINCT FROM NEW.credit_amount THEN
        RAISE EXCEPTION 'CUSTOMER_LEDGER_IMMUTABLE: append-only correction entries are required';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_block_vendor_ledger_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE'
       OR OLD.vendor_id IS DISTINCT FROM NEW.vendor_id
       OR OLD.transaction_date IS DISTINCT FROM NEW.transaction_date
       OR OLD.transaction_type IS DISTINCT FROM NEW.transaction_type
       OR OLD.reference_id IS DISTINCT FROM NEW.reference_id
       OR OLD.reference_no IS DISTINCT FROM NEW.reference_no
       OR OLD.debit_amount IS DISTINCT FROM NEW.debit_amount
       OR OLD.credit_amount IS DISTINCT FROM NEW.credit_amount THEN
        RAISE EXCEPTION 'VENDOR_LEDGER_IMMUTABLE: append-only correction entries are required';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_block_inventory_ledger_mutation()
RETURNS TRIGGER AS $$
BEGIN
    IF TG_OP = 'DELETE'
       OR OLD.item_id IS DISTINCT FROM NEW.item_id
       OR OLD.batch_id IS DISTINCT FROM NEW.batch_id
       OR OLD.variant_id IS DISTINCT FROM NEW.variant_id
       OR OLD.transaction_type IS DISTINCT FROM NEW.transaction_type
       OR OLD.reference_no IS DISTINCT FROM NEW.reference_no
       OR OLD.quantity_change IS DISTINCT FROM NEW.quantity_change THEN
        RAISE EXCEPTION 'INVENTORY_LEDGER_IMMUTABLE: append-only correction entries are required';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_immutability_customer_ledger ON customer_ledger;
CREATE TRIGGER trg_immutability_customer_ledger
    BEFORE UPDATE OR DELETE ON customer_ledger
    FOR EACH ROW
    EXECUTE FUNCTION fn_block_customer_ledger_mutation();

DROP TRIGGER IF EXISTS trg_immutability_vendor_ledger ON vendor_ledger;
CREATE TRIGGER trg_immutability_vendor_ledger
    BEFORE UPDATE OR DELETE ON vendor_ledger
    FOR EACH ROW
    EXECUTE FUNCTION fn_block_vendor_ledger_mutation();

DROP TRIGGER IF EXISTS trg_immutability_inventory_ledger ON inventory_ledger;
CREATE TRIGGER trg_immutability_inventory_ledger
    BEFORE UPDATE OR DELETE ON inventory_ledger
    FOR EACH ROW
    EXECUTE FUNCTION fn_block_inventory_ledger_mutation();

-- -----------------------------------------------------------------------------
-- 4. Tenant-scoped audit chain state; serialized predecessor selection
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS audit_chain_state (
    tenant_id      INTEGER PRIMARY KEY,
    last_audit_id  BIGINT,
    row_count      BIGINT NOT NULL DEFAULT 0,
    terminal_hash  VARCHAR(64) NOT NULL DEFAULT encode(digest('GENESIS', 'sha256'), 'hex'),
    updated_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO audit_chain_state (tenant_id, last_audit_id, row_count, terminal_hash)
SELECT tenant_id, MAX(id), COUNT(*), (ARRAY_AGG(current_hash ORDER BY id DESC))[1]
  FROM audit_log
 WHERE current_hash IS NOT NULL
 GROUP BY tenant_id
ON CONFLICT (tenant_id) DO UPDATE
SET last_audit_id = EXCLUDED.last_audit_id,
    row_count = EXCLUDED.row_count,
    terminal_hash = EXCLUDED.terminal_hash,
    updated_at = CURRENT_TIMESTAMP;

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

    NEW.previous_hash := COALESCE(state_hash, encode(digest('GENESIS', 'sha256'), 'hex'));
    payload := CONCAT(NEW.tenant_id, '|', NEW.user_id, '|', NEW.action, '|',
                      NEW.table_name, '|', NEW.record_id, '|', NEW.previous_hash);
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
        SELECT id, tenant_id, user_id, action, table_name, record_id, previous_hash, current_hash
          FROM audit_log
         WHERE tenant_id = p_tenant_id
         ORDER BY id
    LOOP
        calculated := encode(digest(CONCAT(r.tenant_id, '|', r.user_id, '|', r.action, '|',
                                           r.table_name, '|', r.record_id, '|', r.previous_hash),
                                    'sha256'), 'hex');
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
