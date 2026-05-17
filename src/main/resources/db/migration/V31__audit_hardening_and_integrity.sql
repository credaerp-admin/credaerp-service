-- V31: Audit Hardening & Integrity Fixes
-- Implements: G-1 (GL failure tracking), D-1 (purchase invoice trigger),
--             D-2 (return document triggers), D-3 (role per-tenant uniqueness),
--             S-2 (password expiry), O-3 (archive cutoff guidance column)
-- ============================================================

-- ============================================================
-- G-1: GL Posting Failure Tracking Table
-- Tracks failed double-entry postings so they can be retried/alerted
-- ============================================================
CREATE TABLE IF NOT EXISTS gl_posting_failure (
    id              SERIAL PRIMARY KEY,
    tenant_id       INTEGER NOT NULL,
    source_module   VARCHAR(50) NOT NULL,
    source_id       INTEGER NOT NULL,
    reference_no    VARCHAR(100),
    error_message   TEXT,
    voucher_type    VARCHAR(30),
    net_amount      NUMERIC(18,2),
    retry_count     SMALLINT DEFAULT 0,
    resolved        BOOLEAN DEFAULT FALSE,
    resolved_at     TIMESTAMP,
    resolved_by     INTEGER,
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_gl_posting_failure_unresolved
    ON gl_posting_failure (tenant_id, resolved, created_at DESC)
    WHERE resolved = FALSE;

CREATE UNIQUE INDEX IF NOT EXISTS uq_gl_posting_failure_source
    ON gl_posting_failure (tenant_id, source_module, source_id)
    WHERE resolved = FALSE;

COMMENT ON TABLE gl_posting_failure IS
    'Audit: Tracks failed GL double-entry postings for alerting and manual reconciliation (G-1 fix)';

-- ============================================================
-- D-1: Purchase Invoice Total Validation Trigger
-- Mirrors the sales_invoice integrity trigger for purchases
-- ============================================================
CREATE OR REPLACE FUNCTION fn_validate_purchase_total()
RETURNS TRIGGER AS $$
DECLARE
    sum_items        NUMERIC(18,2);
    invoice_id       INT;
    t_id             INT;
    invoice_net      NUMERIC(18,2);
    r_off            NUMERIC(18,2);
BEGIN
    IF (TG_OP = 'DELETE') THEN
        invoice_id := OLD.purchase_id;
        t_id       := OLD.tenant_id;
    ELSE
        invoice_id := NEW.purchase_id;
        t_id       := NEW.tenant_id;
    END IF;

    SELECT net_amount, COALESCE(round_off, 0)
      INTO invoice_net, r_off
      FROM purchase_invoice
     WHERE id = invoice_id AND tenant_id = t_id;

    -- Only validate if the header exists (allows orphan cleanup without error)
    IF invoice_net IS NULL THEN
        RETURN NULL;
    END IF;

    SELECT COALESCE(SUM(net_amount), 0)
      INTO sum_items
      FROM purchase_item
     WHERE purchase_id = invoice_id AND tenant_id = t_id;

    IF ABS((sum_items + r_off) - invoice_net) > 0.1 THEN
        RAISE EXCEPTION
            'Financial Integrity Violation: Purchase invoice % total mismatch. '
            'Items sum (%) + Rounding (%) vs Invoice net (%)',
            invoice_id, sum_items, r_off, invoice_net;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_validate_purchase_total_items ON purchase_item;
CREATE CONSTRAINT TRIGGER trg_validate_purchase_total_items
    AFTER INSERT OR UPDATE OR DELETE ON purchase_item
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION fn_validate_purchase_total();

-- ============================================================
-- D-2: Sales Return & Purchase Return Total Validation Triggers
-- ============================================================
CREATE OR REPLACE FUNCTION fn_validate_sales_return_total()
RETURNS TRIGGER AS $$
DECLARE
    sum_items    NUMERIC(18,2);
    return_id    INT;
    t_id         INT;
    return_net   NUMERIC(18,2);
BEGIN
    IF (TG_OP = 'DELETE') THEN
        return_id := OLD.return_id;
        t_id      := OLD.tenant_id;
    ELSE
        return_id := NEW.return_id;
        t_id      := NEW.tenant_id;
    END IF;

    SELECT net_amount INTO return_net
      FROM sales_return
     WHERE id = return_id AND tenant_id = t_id;

    IF return_net IS NULL THEN
        RETURN NULL;
    END IF;

    SELECT COALESCE(SUM(net_amount), 0) INTO sum_items
      FROM sales_return_item
     WHERE return_id = return_id AND tenant_id = t_id;

    IF ABS(sum_items - return_net) > 0.1 THEN
        RAISE EXCEPTION
            'Financial Integrity Violation: Sales return % total mismatch. '
            'Items sum (%) vs Return net (%)',
            return_id, sum_items, return_net;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_validate_sales_return_total_items ON sales_return_item;
CREATE CONSTRAINT TRIGGER trg_validate_sales_return_total_items
    AFTER INSERT OR UPDATE OR DELETE ON sales_return_item
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION fn_validate_sales_return_total();

CREATE OR REPLACE FUNCTION fn_validate_purchase_return_total()
RETURNS TRIGGER AS $$
DECLARE
    sum_items    NUMERIC(18,2);
    return_id    INT;
    t_id         INT;
    return_net   NUMERIC(18,2);
BEGIN
    IF (TG_OP = 'DELETE') THEN
        return_id := OLD.return_id;
        t_id      := OLD.tenant_id;
    ELSE
        return_id := NEW.return_id;
        t_id      := NEW.tenant_id;
    END IF;

    SELECT net_amount INTO return_net
      FROM purchase_return
     WHERE id = return_id AND tenant_id = t_id;

    IF return_net IS NULL THEN
        RETURN NULL;
    END IF;

    SELECT COALESCE(SUM(net_amount), 0) INTO sum_items
      FROM purchase_return_item
     WHERE return_id = return_id AND tenant_id = t_id;

    IF ABS(sum_items - return_net) > 0.1 THEN
        RAISE EXCEPTION
            'Financial Integrity Violation: Purchase return % total mismatch. '
            'Items sum (%) vs Return net (%)',
            return_id, sum_items, return_net;
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_validate_purchase_return_total_items ON purchase_return_item;
CREATE CONSTRAINT TRIGGER trg_validate_purchase_return_total_items
    AFTER INSERT OR UPDATE OR DELETE ON purchase_return_item
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION fn_validate_purchase_return_total();

-- ============================================================
-- D-3: Fix role table uniqueness to be per-tenant
-- Previously: UNIQUE(name) was global → blocks same role name across tenants
-- ============================================================
ALTER TABLE role DROP CONSTRAINT IF EXISTS role_name_key;
CREATE UNIQUE INDEX IF NOT EXISTS uq_role_name_tenant ON role (name, tenant_id);

-- ============================================================
-- S-2: Password expiry tracking
-- ============================================================
ALTER TABLE app_user
    ADD COLUMN IF NOT EXISTS password_changed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP;

-- Back-fill existing users so they are not immediately flagged as expired
UPDATE app_user SET password_changed_at = CURRENT_TIMESTAMP WHERE password_changed_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_app_user_password_changed
    ON app_user (tenant_id, password_changed_at);

COMMENT ON COLUMN app_user.password_changed_at IS
    'Timestamp of last password change. Used to enforce 90-day rotation policy (S-2 fix)';

-- ============================================================
-- O-3: Year-end archive scope guard
-- Adds a column so archiveHistoricalData knows FY boundaries
-- (the Java fix handles the logic; this column helps future reporting)
-- ============================================================
ALTER TABLE audit_log_archive
    ADD COLUMN IF NOT EXISTS archived_fy_label VARCHAR(20);

ALTER TABLE inventory_ledger_archive
    ADD COLUMN IF NOT EXISTS archived_fy_label VARCHAR(20);

COMMENT ON COLUMN audit_log_archive.archived_fy_label IS
    'Financial year label (e.g. FY 2024-2025) this archive batch was created for (O-3 fix)';

-- ============================================================
-- Tamper Hardening columns and missing GSTR-1 Cache/Valuation schema additions
-- ============================================================
ALTER TABLE audit_log ADD COLUMN IF NOT EXISTS previous_hash VARCHAR(64);
ALTER TABLE audit_log ADD COLUMN IF NOT EXISTS current_hash VARCHAR(64);

ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS valuation_method VARCHAR(20) DEFAULT 'WEIGHTED_AVERAGE';

-- P3-1: GSTR-1 Materialized Cache for Performance
CREATE UNLOGGED TABLE IF NOT EXISTS gstr1_materialized_cache (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    section VARCHAR(50),
    invoice_no VARCHAR(100),
    invoice_date DATE,
    gstin VARCHAR(20),
    recipient_name VARCHAR(255),
    pos_state_code VARCHAR(10),
    supply_nature VARCHAR(20),
    rate NUMERIC(10,2),
    taxable_value NUMERIC(15,2),
    total_cgst NUMERIC(15,2),
    total_sgst NUMERIC(15,2),
    total_igst NUMERIC(15,2),
    total_tax NUMERIC(15,2),
    total_value NUMERIC(15,2),
    total_invoice_value NUMERIC(15,2),
    reverse_charge BOOLEAN,
    invoice_type VARCHAR(50),
    document_type VARCHAR(50),
    original_invoice_no VARCHAR(100),
    original_invoice_date DATE,
    document_count INT,
    cess_amount NUMERIC(15,2),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_gstr1_cache_lookup ON gstr1_materialized_cache(tenant_id, period_start, period_end);
