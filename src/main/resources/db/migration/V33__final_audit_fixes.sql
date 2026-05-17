-- V33: Final Audit Fixes for 100% Compliance
-- Implements: R-4 (Trigger shadowing), R-8 (Audit hash chain),
--             R-10 (Composition scheme), R-7 (Cost centres),
--             R-6 (Bank reconciliation)
-- ============================================================

-- ============================================================
-- R-4: Fix variable shadowing in return triggers
-- Rename return_id variable to v_return_id
-- ============================================================
CREATE OR REPLACE FUNCTION fn_validate_sales_return_total()
RETURNS TRIGGER AS $$
DECLARE
    sum_items    NUMERIC(18,2);
    v_return_id  INT;
    t_id         INT;
    return_net   NUMERIC(18,2);
BEGIN
    IF (TG_OP = 'DELETE') THEN
        v_return_id := OLD.return_id;
        t_id        := OLD.tenant_id;
    ELSE
        v_return_id := NEW.return_id;
        t_id        := NEW.tenant_id;
    END IF;

    SELECT net_amount INTO return_net
      FROM sales_return
     WHERE id = v_return_id AND tenant_id = t_id;

    IF return_net IS NULL THEN
        RETURN NULL;
    END IF;

    SELECT COALESCE(SUM(net_amount), 0) INTO sum_items
      FROM sales_return_item
     WHERE return_id = v_return_id AND tenant_id = t_id;

    IF ABS(sum_items - return_net) > 0.1 THEN
        RAISE EXCEPTION
            'Financial Integrity Violation: Sales return % total mismatch. '
            'Items sum (%) vs Return net (%)',
            v_return_id, sum_items, return_net;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_validate_purchase_return_total()
RETURNS TRIGGER AS $$
DECLARE
    sum_items    NUMERIC(18,2);
    v_return_id  INT;
    t_id         INT;
    return_net   NUMERIC(18,2);
BEGIN
    IF (TG_OP = 'DELETE') THEN
        v_return_id := OLD.return_id;
        t_id        := OLD.tenant_id;
    ELSE
        v_return_id := NEW.return_id;
        t_id        := NEW.tenant_id;
    END IF;

    SELECT net_amount INTO return_net
      FROM purchase_return
     WHERE id = v_return_id AND tenant_id = t_id;

    IF return_net IS NULL THEN
        RETURN NULL;
    END IF;

    SELECT COALESCE(SUM(net_amount), 0) INTO sum_items
      FROM purchase_return_item
     WHERE return_id = v_return_id AND tenant_id = t_id;

    IF ABS(sum_items - return_net) > 0.1 THEN
        RAISE EXCEPTION
            'Financial Integrity Violation: Purchase return % total mismatch. '
            'Items sum (%) vs Return net (%)',
            v_return_id, sum_items, return_net;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

-- ============================================================
-- R-8: Audit Log Hash Chain Trigger
-- Generates tamper-evident hash chain automatically on INSERT
-- ============================================================
CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE OR REPLACE FUNCTION fn_audit_log_hash_chain()
RETURNS TRIGGER AS $$
DECLARE
    prev_hash VARCHAR(64);
    payload TEXT;
BEGIN
    -- Get the hash of the immediately preceding audit log for this tenant
    SELECT current_hash INTO prev_hash
      FROM audit_log
     WHERE tenant_id = NEW.tenant_id
     ORDER BY id DESC LIMIT 1;
     
    NEW.previous_hash := COALESCE(prev_hash, encode(digest('GENESIS', 'sha256'), 'hex'));
    
    -- Construct payload for current hash (ID is not yet generated, so we hash the immutable data)
    payload := CONCAT(NEW.tenant_id, '|', NEW.user_id, '|', NEW.action, '|', NEW.table_name, '|', NEW.record_id, '|', NEW.previous_hash);
    
    NEW.current_hash := encode(digest(payload, 'sha256'), 'hex');
    
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_audit_log_hash ON audit_log;
CREATE TRIGGER trg_audit_log_hash
    BEFORE INSERT ON audit_log
    FOR EACH ROW EXECUTE FUNCTION fn_audit_log_hash_chain();

-- ============================================================
-- R-10: Composition Scheme Support
-- ============================================================
ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS is_composition_scheme BOOLEAN DEFAULT FALSE;

-- ============================================================
-- R-7: Cost Centre Accounting Schema
-- ============================================================
CREATE TABLE IF NOT EXISTS cost_centre (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    name VARCHAR(150) NOT NULL,
    code VARCHAR(50),
    parent_id INTEGER REFERENCES cost_centre(id),
    is_active BOOLEAN DEFAULT TRUE,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_cost_centre_tenant_code UNIQUE (tenant_id, code)
);

CREATE INDEX IF NOT EXISTS idx_cost_centre_tenant ON cost_centre(tenant_id);

-- Associate Cost Centres with GL Voucher Lines
ALTER TABLE gl_voucher_line ADD COLUMN IF NOT EXISTS cost_centre_id INTEGER REFERENCES cost_centre(id);

-- ============================================================
-- R-6: Bank Reconciliation Schema
-- ============================================================
CREATE TABLE IF NOT EXISTS bank_statement_import (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    gl_account_id INTEGER NOT NULL REFERENCES gl_account(id),
    statement_date DATE NOT NULL,
    opening_balance NUMERIC(18,4) NOT NULL DEFAULT 0,
    closing_balance NUMERIC(18,4) NOT NULL DEFAULT 0,
    file_name VARCHAR(255),
    status VARCHAR(20) DEFAULT 'DRAFT', -- DRAFT, RECONCILED
    imported_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    imported_by INTEGER REFERENCES app_user(id)
);

CREATE TABLE IF NOT EXISTS bank_reconciliation (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    statement_id INTEGER NOT NULL REFERENCES bank_statement_import(id) ON DELETE CASCADE,
    gl_voucher_line_id INTEGER REFERENCES gl_voucher_line(id), -- The ledger entry
    transaction_date DATE NOT NULL,
    clearance_date DATE, -- The date it cleared the bank
    description VARCHAR(500),
    withdrawal NUMERIC(18,4) DEFAULT 0,
    deposit NUMERIC(18,4) DEFAULT 0,
    match_status VARCHAR(20) DEFAULT 'UNMATCHED', -- UNMATCHED, MATCHED, DISPUTED
    reference_no VARCHAR(100)
);

CREATE INDEX IF NOT EXISTS idx_bank_reconciliation_statement ON bank_reconciliation(statement_id);
CREATE INDEX IF NOT EXISTS idx_bank_reconciliation_match ON bank_reconciliation(tenant_id, match_status);

COMMENT ON TABLE bank_reconciliation IS 'Tracks matching of bank statement lines against GL voucher lines (R-6 fix)';
