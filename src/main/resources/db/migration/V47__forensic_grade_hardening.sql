-- =============================================================================
-- V47: Enterprise Forensic-Grade Hardening Phase
-- Implements PostgreSQL database-level locks, closed periods, cryptographic
-- hash-chaining verification, dynamic reconciliation views, and superadmin logging.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. closed_financial_periods, gst_return_period, financial_year_lock
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS gst_return_period (
    id                  BIGSERIAL PRIMARY KEY,
    tenant_id           INTEGER NOT NULL DEFAULT 1,
    return_month        INTEGER NOT NULL CHECK (return_month >= 1 AND return_month <= 12),
    return_year         INTEGER NOT NULL CHECK (return_year >= 2000 AND return_year <= 2100),
    snapshot_locked     BOOLEAN DEFAULT FALSE,
    locked_at           TIMESTAMP,
    locked_by           VARCHAR(100),
    CONSTRAINT uq_gst_period_tenant UNIQUE (tenant_id, return_year, return_month)
);

CREATE TABLE IF NOT EXISTS financial_year_lock (
    id                  BIGSERIAL PRIMARY KEY,
    tenant_id           INTEGER NOT NULL DEFAULT 1,
    fy_start            DATE NOT NULL,
    fy_end              DATE NOT NULL,
    is_locked           BOOLEAN DEFAULT TRUE,
    locked_at           TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    locked_by           VARCHAR(100),
    CONSTRAINT uq_fy_lock_tenant UNIQUE (tenant_id, fy_start, fy_end)
);

-- -----------------------------------------------------------------------------
-- 2. Locked Period Check Trigger Function
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_verify_period_lock()
RETURNS TRIGGER AS $$
DECLARE
    txn_date DATE;
    t_id INTEGER;
    is_locked BOOLEAN;
BEGIN
    -- Extract date and tenant
    IF TG_OP = 'DELETE' THEN
        t_id := COALESCE(OLD.tenant_id, 1);
        IF TG_TABLE_NAME IN ('sales_invoice', 'purchase_invoice') THEN
            txn_date := COALESCE(OLD.invoice_date::DATE, OLD.created_at::DATE);
        ELSIF TG_TABLE_NAME = 'gl_voucher' THEN
            txn_date := OLD.voucher_date;
        ELSE
            txn_date := OLD.created_at::DATE;
        END IF;
    ELSE
        t_id := COALESCE(NEW.tenant_id, 1);
        IF TG_TABLE_NAME IN ('sales_invoice', 'purchase_invoice') THEN
            txn_date := COALESCE(NEW.invoice_date::DATE, NEW.created_at::DATE);
        ELSIF TG_TABLE_NAME = 'gl_voucher' THEN
            txn_date := NEW.voucher_date;
        ELSE
            txn_date := NEW.created_at::DATE;
        END IF;
    END IF;

    -- 1. Check Day Closure Lock
    SELECT EXISTS (
        SELECT 1 FROM day_closure 
        WHERE tenant_id = t_id AND closure_date = txn_date AND status = 'CLOSED'
    ) INTO is_locked;
    
    IF is_locked THEN
        RAISE EXCEPTION USING 
            ERRCODE = '45001',
            MESSAGE = 'CLOSED_PERIOD_VIOLATION: Cannot write or modify records. Day ' || txn_date || ' is already CLOSED.';
    END IF;

    -- 2. Check GST return lock
    SELECT EXISTS (
        SELECT 1 FROM gst_return_period
        WHERE tenant_id = t_id
          AND return_year = EXTRACT(YEAR FROM txn_date)::INTEGER
          AND return_month = EXTRACT(MONTH FROM txn_date)::INTEGER
          AND snapshot_locked = TRUE
    ) INTO is_locked;

    IF is_locked THEN
        RAISE EXCEPTION USING 
            ERRCODE = '45002',
            MESSAGE = 'CLOSED_PERIOD_VIOLATION: Cannot write or modify records. GST return period for ' || txn_date || ' is locked/filed.';
    END IF;

    -- 3. Check Financial Year Lock
    SELECT EXISTS (
        SELECT 1 FROM financial_year_lock
        WHERE tenant_id = t_id
          AND txn_date >= fy_start
          AND txn_date <= fy_end
          AND is_locked = TRUE
    ) INTO is_locked;

    IF is_locked THEN
        RAISE EXCEPTION USING 
            ERRCODE = '45003',
            MESSAGE = 'CLOSED_PERIOD_VIOLATION: Cannot write or modify records. Financial Year is locked.';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- -----------------------------------------------------------------------------
-- 3. Register Period Lock Triggers
-- -----------------------------------------------------------------------------
CREATE TRIGGER trg_period_lock_sales_invoice
    BEFORE INSERT OR UPDATE OR DELETE ON sales_invoice
    FOR EACH ROW EXECUTE FUNCTION fn_verify_period_lock();

CREATE TRIGGER trg_period_lock_purchase_invoice
    BEFORE INSERT OR UPDATE OR DELETE ON purchase_invoice
    FOR EACH ROW EXECUTE FUNCTION fn_verify_period_lock();

CREATE TRIGGER trg_period_lock_gl_voucher
    BEFORE INSERT OR UPDATE OR DELETE ON gl_voucher
    FOR EACH ROW EXECUTE FUNCTION fn_verify_period_lock();

-- -----------------------------------------------------------------------------
-- 4. Unified Views (Archive-Safe Reporting Engine)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE VIEW v_unified_audit_log AS
SELECT id, table_name, record_id, action, old_values, new_values, description, user_id, username, ip_address, tenant_id, created_at, 'ACTIVE' AS partition_source
FROM audit_log
UNION ALL
SELECT id, table_name, record_id, action, old_values, new_values, description, user_id, username, ip_address, tenant_id, created_at, 'ARCHIVE' AS partition_source
FROM audit_log_archive;

CREATE OR REPLACE VIEW v_unified_inventory_ledger AS
SELECT id, tenant_id, item_id, batch_id, variant_id, batch_no, transaction_type, reference_no, quantity_change, user_id, created_at, 'ACTIVE' AS partition_source
FROM inventory_ledger
UNION ALL
SELECT id, tenant_id, item_id, batch_id, variant_id, batch_no, transaction_type, reference_no, quantity_change, user_id, created_at, 'ARCHIVE' AS partition_source
FROM inventory_ledger_archive;

-- -----------------------------------------------------------------------------
-- 5. Sub-Ledger Verification Views
-- -----------------------------------------------------------------------------
CREATE OR REPLACE VIEW v_customer_current_balances AS
SELECT 
    c.tenant_id,
    c.id AS customer_id,
    c.name,
    COALESCE(SUM(cl.debit_amount - cl.credit_amount), 0) AS calculated_balance
FROM customer c
LEFT JOIN customer_ledger cl ON cl.customer_id = c.id
GROUP BY c.tenant_id, c.id, c.name;

CREATE OR REPLACE VIEW v_customer_balance_drift AS
SELECT 
    c.id AS customer_id,
    c.name,
    c.current_balance AS cached_balance,
    v.calculated_balance,
    (c.current_balance - v.calculated_balance) AS balance_drift
FROM customer c
JOIN v_customer_current_balances v ON v.customer_id = c.id
WHERE ABS(c.current_balance - v.calculated_balance) > 0.001;

CREATE OR REPLACE VIEW v_vendor_current_balances AS
SELECT 
    v.tenant_id,
    v.id AS vendor_id,
    v.name,
    COALESCE(SUM(vl.credit_amount - vl.debit_amount), 0) AS calculated_balance
FROM vendor v
LEFT JOIN vendor_ledger vl ON vl.vendor_id = v.id
GROUP BY v.tenant_id, v.id, v.name;

CREATE OR REPLACE VIEW v_vendor_balance_drift AS
SELECT 
    v.id AS vendor_id,
    v.name,
    v.outstanding_balance AS cached_balance,
    vcb.calculated_balance,
    (v.outstanding_balance - vcb.calculated_balance) AS balance_drift
FROM vendor v
JOIN v_vendor_current_balances vcb ON vcb.vendor_id = v.id
WHERE ABS(v.outstanding_balance - vcb.calculated_balance) > 0.001;

-- -----------------------------------------------------------------------------
-- 6. Superadmin Tamper Logging
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS superadmin_tamper_log (
    id              BIGSERIAL PRIMARY KEY,
    event_time      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    username        VARCHAR(100),
    client_addr     INET,
    command_tag     VARCHAR(100),
    object_type     VARCHAR(100),
    schema_name     VARCHAR(100),
    object_identity TEXT
);

CREATE OR REPLACE FUNCTION fn_log_ddl_tamper()
RETURNS event_trigger AS $$
BEGIN
    INSERT INTO public.superadmin_tamper_log (username, client_addr, command_tag, object_type, schema_name, object_identity)
    VALUES (session_user, inet_client_addr(), tg_tag, tg_event, current_schema(), 'DDL Execution Captured');
END;
$$ LANGUAGE plpgsql;

DROP EVENT TRIGGER IF EXISTS trg_capture_ddl_tamper;
CREATE EVENT TRIGGER trg_capture_ddl_tamper 
    ON ddl_command_end 
    EXECUTE FUNCTION fn_log_ddl_tamper();

-- -----------------------------------------------------------------------------
-- 7. Verification Procedures & Daily Invariant Verification
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_verify_audit_chain(t_id INTEGER)
RETURNS TABLE(
    broken_link_id BIGINT,
    expected_prev_hash VARCHAR(64),
    actual_prev_hash VARCHAR(64),
    tampered_row_id BIGINT
) AS $$
DECLARE
    r RECORD;
    calculated_hash VARCHAR(64);
    last_hash VARCHAR(64) := encode(digest('GENESIS', 'sha256'), 'hex');
    is_first BOOLEAN := TRUE;
BEGIN
    FOR r IN 
        SELECT id, previous_hash, current_hash, tenant_id, user_id, action, table_name, record_id
        FROM audit_log
        WHERE tenant_id = t_id
        ORDER BY id ASC
    LOOP
        -- For the first row, previous_hash should be GENESIS hash
        IF is_first THEN
            IF r.previous_hash IS DISTINCT FROM last_hash THEN
                broken_link_id := r.id;
                expected_prev_hash := last_hash;
                actual_prev_hash := r.previous_hash;
                RETURN NEXT;
            END IF;
            is_first := FALSE;
        ELSE
            -- Verify link continuity
            IF r.previous_hash IS DISTINCT FROM last_hash THEN
                broken_link_id := r.id;
                expected_prev_hash := last_hash;
                actual_prev_hash := r.previous_hash;
                RETURN NEXT;
            END IF;
        END IF;

        -- Recalculate row hash (matching CONCAT in V33)
        calculated_hash := encode(digest(CONCAT(r.tenant_id, '|', r.user_id, '|', r.action, '|', r.table_name, '|', r.record_id, '|', r.previous_hash), 'sha256'), 'hex');

        IF r.current_hash IS DISTINCT FROM calculated_hash THEN
            tampered_row_id := r.id;
            RETURN NEXT;
        END IF;

        last_hash := r.current_hash;
    END LOOP;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_verify_daily_invariants(t_id INTEGER, check_date DATE)
RETURNS BOOLEAN AS $$
DECLARE
    tb_drift NUMERIC(14,2);
    ar_drift NUMERIC(14,2);
    chain_breaks INTEGER;
BEGIN
    -- 1. Check Trial Balance Equality
    SELECT ABS(SUM(debit) - SUM(credit)) INTO tb_drift
    FROM gl_voucher_line vl
    JOIN gl_voucher v ON v.id = vl.voucher_id
    WHERE v.tenant_id = t_id;

    IF tb_drift > 0.001 THEN
        RAISE EXCEPTION 'INVARIANT_VIOLATION: Trial balance is unbalanced by Rs. %. Closure blocked.', tb_drift;
    END IF;

    -- 2. Check Accounts Receivable Control vs Customer Sub-ledger
    SELECT ABS(COALESCE(gl.gl_balance, 0) - COALESCE(sub.sub_balance, 0)) INTO ar_drift
    FROM (
        SELECT SUM(vl.debit - vl.credit) AS gl_balance
        FROM gl_voucher_line vl
        JOIN gl_account a ON a.id = vl.account_id
        WHERE a.code = 'AR_TRADE' AND vl.tenant_id = t_id
    ) gl, (
        SELECT SUM(debit_amount - credit_amount) AS sub_balance
        FROM customer_ledger
        WHERE tenant_id = t_id
    ) sub;

    IF ar_drift > 0.01 THEN
        RAISE EXCEPTION 'INVARIANT_VIOLATION: AR control account drifts from customer sub-ledgers by Rs. %. Closure blocked.', ar_drift;
    END IF;

    -- 3. Check Cryptographic Audit Chains
    SELECT COUNT(*) INTO chain_breaks FROM fn_verify_audit_chain(t_id);
    IF chain_breaks > 0 THEN
        RAISE EXCEPTION 'INVARIANT_VIOLATION: Tampering detected. Cryptographic audit chain contains % broken link(s).', chain_breaks;
    END IF;

    RETURN TRUE;
END;
$$ LANGUAGE plpgsql;
