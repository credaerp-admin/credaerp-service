-- =============================================================================
-- V49: Enterprise Forensic Immutability
-- Strengthens append-only behavior, closed-period protections, hash-chain
-- verification, nightly checks, and tamper alerting.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS forensic_integrity_check (
    id              BIGSERIAL PRIMARY KEY,
    check_name      VARCHAR(100) NOT NULL,
    severity        VARCHAR(10) NOT NULL DEFAULT 'INFO',
    result          VARCHAR(10) NOT NULL,
    finding_count   INTEGER NOT NULL DEFAULT 0,
    detail          TEXT,
    checked_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    tenant_id       INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX IF NOT EXISTS idx_forensic_integrity_check_recent
    ON forensic_integrity_check (tenant_id, checked_at DESC);

CREATE TABLE IF NOT EXISTS forensic_chain_anchor (
    id              BIGSERIAL PRIMARY KEY,
    tenant_id       INTEGER NOT NULL DEFAULT 1,
    chain_name      VARCHAR(80) NOT NULL,
    min_row_id      BIGINT,
    max_row_id      BIGINT,
    row_count       BIGINT NOT NULL DEFAULT 0,
    terminal_hash   VARCHAR(64),
    computed_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (tenant_id, chain_name, max_row_id)
);

CREATE TABLE IF NOT EXISTS forensic_tamper_alert (
    id              BIGSERIAL PRIMARY KEY,
    detected_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    tenant_id       INTEGER NOT NULL DEFAULT 1,
    severity        VARCHAR(10) NOT NULL,
    alert_type      VARCHAR(80) NOT NULL,
    entity_table    VARCHAR(120),
    entity_id       BIGINT,
    detail          TEXT,
    payload_json    JSONB,
    acknowledged    BOOLEAN NOT NULL DEFAULT FALSE,
    acknowledged_at TIMESTAMP,
    acknowledged_by INTEGER
);

CREATE INDEX IF NOT EXISTS idx_forensic_tamper_alert_open
    ON forensic_tamper_alert (tenant_id, severity, detected_at DESC)
    WHERE acknowledged = FALSE;

CREATE OR REPLACE FUNCTION fn_block_append_only_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION USING
        ERRCODE = '45010',
        MESSAGE = 'FORENSIC_APPEND_ONLY_VIOLATION: ' || TG_TABLE_NAME || ' is append-only. Post a reversal/correction entry instead.';
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_block_closed_gst_period_mutation()
RETURNS TRIGGER AS $$
DECLARE
    txn_date DATE;
    period_key VARCHAR(7);
    t_id INTEGER;
    payload JSONB;
BEGIN
    payload := to_jsonb(COALESCE(NEW, OLD));
    t_id := COALESCE(NULLIF(payload->>'tenant_id', '')::integer, 1);
    txn_date := COALESCE(
        NULLIF(payload->>'invoice_date', '')::date,
        NULLIF(payload->>'return_date', '')::date,
        NULLIF(payload->>'voucher_date', '')::date,
        NULLIF(payload->>'created_at', '')::date
    );
    IF txn_date IS NULL THEN
        RETURN COALESCE(NEW, OLD);
    END IF;

    period_key := to_char(txn_date, 'YYYY-MM');
    IF EXISTS (
        SELECT 1 FROM gst_filing_period
        WHERE tenant_id = t_id
          AND tax_period = period_key
          AND (
              COALESCE(snapshot_locked, FALSE) = TRUE
              OR UPPER(COALESCE(gstr1_status, 'OPEN')) IN ('EXPORTED', 'FILED', 'LOCKED')
              OR UPPER(COALESCE(gstr3b_status, 'OPEN')) IN ('FILED', 'LOCKED')
          )
    ) THEN
        RAISE EXCEPTION USING
            ERRCODE = '45011',
            MESSAGE = 'GST_FILED_PERIOD_IMMUTABLE: period ' || period_key || ' is locked/filed. Use amendment or reversal entries.';
    END IF;

    RETURN COALESCE(NEW, OLD);
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_block_closed_financial_year_mutation()
RETURNS TRIGGER AS $$
DECLARE
    txn_date DATE;
    t_id INTEGER;
    payload JSONB;
BEGIN
    payload := to_jsonb(COALESCE(NEW, OLD));
    t_id := COALESCE(NULLIF(payload->>'tenant_id', '')::integer, 1);
    txn_date := COALESCE(
        NULLIF(payload->>'invoice_date', '')::date,
        NULLIF(payload->>'return_date', '')::date,
        NULLIF(payload->>'voucher_date', '')::date,
        NULLIF(payload->>'created_at', '')::date
    );
    IF txn_date IS NULL THEN
        RETURN COALESCE(NEW, OLD);
    END IF;

    IF EXISTS (
        SELECT 1 FROM financial_year_lock
        WHERE tenant_id = t_id
          AND is_locked = TRUE
          AND txn_date BETWEEN fy_start AND fy_end
    ) OR EXISTS (
        SELECT 1 FROM financial_year_closure
        WHERE tenant_id = t_id
          AND status = 'CLOSED'
          AND txn_date BETWEEN fy_start_date AND fy_end_date
    ) THEN
        RAISE EXCEPTION USING
            ERRCODE = '45012',
            MESSAGE = 'FINANCIAL_YEAR_IMMUTABLE: transaction date falls in a closed financial year. Use reversal entries in an open period.';
    END IF;

    RETURN COALESCE(NEW, OLD);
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
        SELECT DISTINCT ON (id) id, tenant_id, user_id, action, table_name, record_id, previous_hash, current_hash, 'audit_log' AS src
        FROM (
            SELECT id, tenant_id, user_id, action, table_name, record_id, previous_hash, current_hash FROM audit_log WHERE tenant_id = p_tenant_id
            UNION ALL
            SELECT id, tenant_id, user_id, action, table_name, record_id, previous_hash, current_hash FROM audit_log_archive WHERE tenant_id = p_tenant_id
        ) u
        ORDER BY id, current_hash NULLS LAST
    LOOP
        calculated_hash := encode(digest(CONCAT(r.tenant_id, '|', r.user_id, '|', r.action, '|', r.table_name, '|', r.record_id, '|', r.previous_hash), 'sha256'), 'hex');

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

CREATE OR REPLACE FUNCTION fn_anchor_audit_chain(p_tenant_id INTEGER)
RETURNS BIGINT AS $$
DECLARE
    max_id BIGINT;
    min_id BIGINT;
    cnt BIGINT;
    terminal VARCHAR(64);
    anchor_id BIGINT;
BEGIN
    SELECT MIN(id), MAX(id), COUNT(*)
    INTO min_id, max_id, cnt
    FROM audit_log
    WHERE tenant_id = p_tenant_id;

    SELECT current_hash
    INTO terminal
    FROM audit_log
    WHERE tenant_id = p_tenant_id
    ORDER BY id DESC
    LIMIT 1;

    INSERT INTO forensic_chain_anchor (tenant_id, chain_name, min_row_id, max_row_id, row_count, terminal_hash)
    VALUES (p_tenant_id, 'audit_log', min_id, max_id, COALESCE(cnt, 0), terminal)
    ON CONFLICT (tenant_id, chain_name, max_row_id) DO UPDATE
    SET row_count = EXCLUDED.row_count,
        terminal_hash = EXCLUDED.terminal_hash,
        computed_at = CURRENT_TIMESTAMP
    RETURNING id INTO anchor_id;

    RETURN anchor_id;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_raise_forensic_tamper_alerts(p_tenant_id INTEGER)
RETURNS INTEGER AS $$
DECLARE
    inserted_count INTEGER := 0;
    inserted_now INTEGER;
BEGIN
    INSERT INTO forensic_tamper_alert (tenant_id, severity, alert_type, entity_table, entity_id, detail, payload_json)
    SELECT
        p_tenant_id,
        'CRITICAL',
        issue,
        source_table,
        row_id,
        'Audit hash-chain verification failed',
        jsonb_build_object('expected_hash', expected_hash, 'actual_hash', actual_hash)
    FROM fn_verify_audit_chain_enterprise(p_tenant_id) v
    WHERE NOT EXISTS (
        SELECT 1
        FROM forensic_tamper_alert a
        WHERE a.tenant_id = p_tenant_id
          AND a.alert_type = v.issue
          AND a.entity_table = v.source_table
          AND a.entity_id = v.row_id
          AND a.acknowledged = FALSE
    );
    GET DIAGNOSTICS inserted_now = ROW_COUNT;
    inserted_count := inserted_count + inserted_now;

    INSERT INTO forensic_tamper_alert (tenant_id, severity, alert_type, entity_table, entity_id, detail, payload_json)
    SELECT
        p_tenant_id,
        'HIGH',
        'CUSTOMER_LEDGER_DRIFT',
        'customer',
        customer_id,
        'Customer cached balance differs from customer ledger sum',
        jsonb_build_object('cached_balance', cached_balance, 'calculated_balance', calculated_balance, 'balance_drift', balance_drift)
    FROM v_customer_balance_drift d
    WHERE NOT EXISTS (
        SELECT 1
        FROM forensic_tamper_alert a
        WHERE a.tenant_id = p_tenant_id
          AND a.alert_type = 'CUSTOMER_LEDGER_DRIFT'
          AND a.entity_table = 'customer'
          AND a.entity_id = d.customer_id
          AND a.acknowledged = FALSE
    );
    GET DIAGNOSTICS inserted_now = ROW_COUNT;
    inserted_count := inserted_count + inserted_now;

    INSERT INTO forensic_tamper_alert (tenant_id, severity, alert_type, entity_table, entity_id, detail, payload_json)
    SELECT
        p_tenant_id,
        'HIGH',
        'VENDOR_LEDGER_DRIFT',
        'vendor',
        vendor_id,
        'Vendor cached balance differs from vendor ledger sum',
        jsonb_build_object('cached_balance', cached_balance, 'calculated_balance', calculated_balance, 'balance_drift', balance_drift)
    FROM v_vendor_balance_drift d
    WHERE NOT EXISTS (
        SELECT 1
        FROM forensic_tamper_alert a
        WHERE a.tenant_id = p_tenant_id
          AND a.alert_type = 'VENDOR_LEDGER_DRIFT'
          AND a.entity_table = 'vendor'
          AND a.entity_id = d.vendor_id
          AND a.acknowledged = FALSE
    );
    GET DIAGNOSTICS inserted_now = ROW_COUNT;
    inserted_count := inserted_count + inserted_now;

    INSERT INTO forensic_tamper_alert (tenant_id, severity, alert_type, entity_table, entity_id, detail, payload_json)
    SELECT
        v.tenant_id,
        'CRITICAL',
        'UNBALANCED_GL_VOUCHER',
        'gl_voucher',
        v.id,
        'Posted GL voucher does not balance to zero',
        jsonb_build_object('debit_total', SUM(l.debit), 'credit_total', SUM(l.credit))
    FROM gl_voucher v
    JOIN gl_voucher_line l ON l.voucher_id = v.id AND l.tenant_id = v.tenant_id
    WHERE v.tenant_id = p_tenant_id
      AND v.status = 'POSTED'
    GROUP BY v.tenant_id, v.id
    HAVING ABS(SUM(l.debit) - SUM(l.credit)) > 0.001
       AND NOT EXISTS (
            SELECT 1
            FROM forensic_tamper_alert a
            WHERE a.tenant_id = v.tenant_id
              AND a.alert_type = 'UNBALANCED_GL_VOUCHER'
              AND a.entity_table = 'gl_voucher'
              AND a.entity_id = v.id
              AND a.acknowledged = FALSE
       );
    GET DIAGNOSTICS inserted_now = ROW_COUNT;
    inserted_count := inserted_count + inserted_now;

    RETURN inserted_count;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_run_nightly_forensic_integrity_checks(p_tenant_id INTEGER)
RETURNS INTEGER AS $$
DECLARE
    findings INTEGER;
    total_findings INTEGER := 0;
BEGIN
    SELECT COUNT(*) INTO findings FROM fn_verify_audit_chain_enterprise(p_tenant_id);
    total_findings := total_findings + findings;
    INSERT INTO forensic_integrity_check (check_name, severity, result, finding_count, detail, tenant_id)
    VALUES ('audit_hash_chain', CASE WHEN findings > 0 THEN 'CRITICAL' ELSE 'INFO' END,
            CASE WHEN findings > 0 THEN 'FAILED' ELSE 'PASSED' END,
            findings, 'Active/archive audit hash-chain continuity', p_tenant_id);

    SELECT COUNT(*) INTO findings
    FROM v_customer_balance_drift;
    total_findings := total_findings + findings;
    INSERT INTO forensic_integrity_check (check_name, severity, result, finding_count, detail, tenant_id)
    VALUES ('customer_balance_drift', CASE WHEN findings > 0 THEN 'WARN' ELSE 'INFO' END,
            CASE WHEN findings > 0 THEN 'FAILED' ELSE 'PASSED' END,
            findings, 'Cached customer balances versus ledger sum', p_tenant_id);

    SELECT COUNT(*) INTO findings
    FROM v_vendor_balance_drift;
    total_findings := total_findings + findings;
    INSERT INTO forensic_integrity_check (check_name, severity, result, finding_count, detail, tenant_id)
    VALUES ('vendor_balance_drift', CASE WHEN findings > 0 THEN 'WARN' ELSE 'INFO' END,
            CASE WHEN findings > 0 THEN 'FAILED' ELSE 'PASSED' END,
            findings, 'Cached vendor balances versus ledger sum', p_tenant_id);

    PERFORM fn_anchor_audit_chain(p_tenant_id);
    PERFORM fn_raise_forensic_tamper_alerts(p_tenant_id);
    RETURN total_findings;
END;
$$ LANGUAGE plpgsql;

-- Append-only triggers.
DROP TRIGGER IF EXISTS trg_append_only_audit_log ON audit_log;
CREATE TRIGGER trg_append_only_audit_log
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION fn_block_append_only_mutation();

DROP TRIGGER IF EXISTS trg_append_only_audit_log_archive ON audit_log_archive;
CREATE TRIGGER trg_append_only_audit_log_archive
    BEFORE UPDATE OR DELETE ON audit_log_archive
    FOR EACH ROW EXECUTE FUNCTION fn_block_append_only_mutation();

DROP TRIGGER IF EXISTS trg_append_only_inventory_ledger ON inventory_ledger;
CREATE TRIGGER trg_append_only_inventory_ledger
    BEFORE UPDATE OR DELETE ON inventory_ledger
    FOR EACH ROW EXECUTE FUNCTION fn_block_append_only_mutation();

DROP TRIGGER IF EXISTS trg_append_only_inventory_ledger_archive ON inventory_ledger_archive;
CREATE TRIGGER trg_append_only_inventory_ledger_archive
    BEFORE UPDATE OR DELETE ON inventory_ledger_archive
    FOR EACH ROW EXECUTE FUNCTION fn_block_append_only_mutation();

DROP TRIGGER IF EXISTS trg_append_only_narcotics_register ON narcotics_register;
CREATE TRIGGER trg_append_only_narcotics_register
    BEFORE UPDATE OR DELETE ON narcotics_register
    FOR EACH ROW EXECUTE FUNCTION fn_block_append_only_mutation();

DROP TRIGGER IF EXISTS trg_append_only_h1_register ON h1_dispensing_register;
CREATE TRIGGER trg_append_only_h1_register
    BEFORE UPDATE OR DELETE ON h1_dispensing_register
    FOR EACH ROW EXECUTE FUNCTION fn_block_append_only_mutation();

-- Closed-period protection on mutable business tables.
DROP TRIGGER IF EXISTS trg_gst_lock_sales_invoice ON sales_invoice;
CREATE TRIGGER trg_gst_lock_sales_invoice
    BEFORE INSERT OR UPDATE OR DELETE ON sales_invoice
    FOR EACH ROW EXECUTE FUNCTION fn_block_closed_gst_period_mutation();

DROP TRIGGER IF EXISTS trg_gst_lock_purchase_invoice ON purchase_invoice;
CREATE TRIGGER trg_gst_lock_purchase_invoice
    BEFORE INSERT OR UPDATE OR DELETE ON purchase_invoice
    FOR EACH ROW EXECUTE FUNCTION fn_block_closed_gst_period_mutation();

DROP TRIGGER IF EXISTS trg_fy_lock_sales_invoice ON sales_invoice;
CREATE TRIGGER trg_fy_lock_sales_invoice
    BEFORE INSERT OR UPDATE OR DELETE ON sales_invoice
    FOR EACH ROW EXECUTE FUNCTION fn_block_closed_financial_year_mutation();

DROP TRIGGER IF EXISTS trg_fy_lock_purchase_invoice ON purchase_invoice;
CREATE TRIGGER trg_fy_lock_purchase_invoice
    BEFORE INSERT OR UPDATE OR DELETE ON purchase_invoice
    FOR EACH ROW EXECUTE FUNCTION fn_block_closed_financial_year_mutation();

DROP TRIGGER IF EXISTS trg_fy_lock_gl_voucher ON gl_voucher;
CREATE TRIGGER trg_fy_lock_gl_voucher
    BEFORE INSERT OR UPDATE OR DELETE ON gl_voucher
    FOR EACH ROW EXECUTE FUNCTION fn_block_closed_financial_year_mutation();
