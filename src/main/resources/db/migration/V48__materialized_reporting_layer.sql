-- =============================================================================
-- V48: Materialized Reporting Layer
-- Pre-aggregates high-cost reporting/dashboard data so dashboards never aggregate
-- raw ledger tables live. Supports concurrent refresh via unique indexes.
-- =============================================================================

CREATE TABLE IF NOT EXISTS report_refresh_state (
    report_name         VARCHAR(80) PRIMARY KEY,
    last_full_refresh_at TIMESTAMP,
    last_incremental_refresh_at TIMESTAMP,
    last_requested_at   TIMESTAMP,
    refresh_status      VARCHAR(20) NOT NULL DEFAULT 'STALE',
    last_error          TEXT,
    updated_at          TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS report_refresh_queue (
    id              BIGSERIAL PRIMARY KEY,
    report_name     VARCHAR(80) NOT NULL,
    tenant_id       INTEGER NOT NULL DEFAULT 1,
    period_start    DATE,
    period_end      DATE,
    reason          VARCHAR(120),
    status          VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    requested_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at      TIMESTAMP,
    completed_at    TIMESTAMP,
    error_detail    TEXT
);

CREATE INDEX IF NOT EXISTS idx_report_refresh_queue_pending
    ON report_refresh_queue (status, requested_at)
    WHERE status = 'PENDING';

-- -----------------------------------------------------------------------------
-- 1. Monthly sales margin
-- -----------------------------------------------------------------------------
DROP MATERIALIZED VIEW IF EXISTS mvw_monthly_sales_margin CASCADE;
CREATE MATERIALIZED VIEW mvw_monthly_sales_margin AS
WITH sales_base AS (
    SELECT
        si.tenant_id,
        date_trunc('month', sinv.invoice_date)::date AS month_start,
        COALESCE(si.taxable_value, 0) AS taxable_value,
        COALESCE(si.tax_amount, 0) AS tax_amount,
        COALESCE(si.net_amount, 0) AS net_amount,
        COALESCE(si.purchase_rate, 0) *
            (COALESCE(si.quantity, 0)::numeric * COALESCE(si.unit_ratio, 1) + COALESCE(si.loose_quantity, 0)::numeric) AS cost_value
    FROM sales_item si
    JOIN sales_invoice sinv ON sinv.id = si.sales_id AND sinv.tenant_id = si.tenant_id
    WHERE sinv.status IS NULL OR UPPER(sinv.status) <> 'CANCELLED'
),
return_base AS (
    SELECT
        sri.tenant_id,
        date_trunc('month', sr.return_date)::date AS month_start,
        -COALESCE(sri.taxable_value, 0) AS taxable_value,
        -COALESCE(sri.tax_amount, 0) AS tax_amount,
        -COALESCE(sri.net_amount, 0) AS net_amount,
        -COALESCE(si.purchase_rate, 0) *
            (COALESCE(sri.quantity, 0)::numeric * COALESCE(si.unit_ratio, 1) + COALESCE(sri.loose_quantity, 0)::numeric) AS cost_value
    FROM sales_return_item sri
    JOIN sales_return sr ON sr.id = sri.return_id AND sr.tenant_id = sri.tenant_id
    LEFT JOIN sales_item si ON si.id = sri.sales_item_id AND si.tenant_id = sri.tenant_id
)
SELECT
    tenant_id,
    month_start,
    (month_start + INTERVAL '1 month - 1 day')::date AS month_end,
    COUNT(*) AS line_count,
    COALESCE(SUM(taxable_value), 0) AS taxable_value,
    COALESCE(SUM(tax_amount), 0) AS tax_amount,
    COALESCE(SUM(net_amount), 0) AS net_sales,
    COALESCE(SUM(cost_value), 0) AS cost_value,
    COALESCE(SUM(net_amount - cost_value), 0) AS gross_margin,
    CASE WHEN COALESCE(SUM(net_amount), 0) = 0 THEN 0
         ELSE ROUND((SUM(net_amount - cost_value) / NULLIF(SUM(net_amount), 0)) * 100, 2)
    END AS margin_pct,
    CURRENT_TIMESTAMP AS refreshed_at
FROM (
    SELECT * FROM sales_base
    UNION ALL
    SELECT * FROM return_base
) x
GROUP BY tenant_id, month_start
WITH DATA;

CREATE UNIQUE INDEX IF NOT EXISTS uq_mvw_monthly_sales_margin
    ON mvw_monthly_sales_margin (tenant_id, month_start);

-- -----------------------------------------------------------------------------
-- 2. HSN tax distribution
-- -----------------------------------------------------------------------------
DROP MATERIALIZED VIEW IF EXISTS mvw_hsn_tax_distribution CASCADE;
CREATE MATERIALIZED VIEW mvw_hsn_tax_distribution AS
WITH hsn_base AS (
    SELECT
        si.tenant_id,
        date_trunc('month', sinv.invoice_date)::date AS month_start,
        COALESCE(NULLIF(regexp_replace(COALESCE(si.hsn_code, ''), '[^0-9]', '', 'g'), ''), 'UNSPECIFIED') AS hsn_code,
        COALESCE(si.tax_percent, 0) AS tax_rate,
        COALESCE(si.taxable_value, 0) AS taxable_value,
        COALESCE(si.cgst_amount, 0) AS cgst_amount,
        COALESCE(si.sgst_amount, 0) AS sgst_amount,
        COALESCE(si.igst_amount, 0) AS igst_amount,
        COALESCE(si.cess_amount, 0) AS cess_amount,
        COALESCE(si.tax_amount, 0) AS total_tax,
        COALESCE(si.net_amount, 0) AS total_value
    FROM sales_item si
    JOIN sales_invoice sinv ON sinv.id = si.sales_id AND sinv.tenant_id = si.tenant_id
    WHERE sinv.status IS NULL OR UPPER(sinv.status) <> 'CANCELLED'
    UNION ALL
    SELECT
        sri.tenant_id,
        date_trunc('month', sr.return_date)::date AS month_start,
        COALESCE(NULLIF(regexp_replace(COALESCE(si.hsn_code, ''), '[^0-9]', '', 'g'), ''), 'UNSPECIFIED') AS hsn_code,
        COALESCE(sri.tax_percent, 0) AS tax_rate,
        -COALESCE(sri.taxable_value, 0),
        -COALESCE(sri.cgst_amount, 0),
        -COALESCE(sri.sgst_amount, 0),
        -COALESCE(sri.igst_amount, 0),
        -COALESCE(sri.cess_amount, 0),
        -COALESCE(sri.tax_amount, 0),
        -COALESCE(sri.net_amount, 0)
    FROM sales_return_item sri
    JOIN sales_return sr ON sr.id = sri.return_id AND sr.tenant_id = sri.tenant_id
    LEFT JOIN sales_item si ON si.id = sri.sales_item_id AND si.tenant_id = sri.tenant_id
)
SELECT
    tenant_id,
    month_start,
    hsn_code,
    tax_rate,
    COUNT(*) AS line_count,
    COALESCE(SUM(taxable_value), 0) AS taxable_value,
    COALESCE(SUM(cgst_amount), 0) AS cgst_amount,
    COALESCE(SUM(sgst_amount), 0) AS sgst_amount,
    COALESCE(SUM(igst_amount), 0) AS igst_amount,
    COALESCE(SUM(cess_amount), 0) AS cess_amount,
    COALESCE(SUM(total_tax), 0) AS total_tax,
    COALESCE(SUM(total_value), 0) AS total_value,
    CURRENT_TIMESTAMP AS refreshed_at
FROM hsn_base
GROUP BY tenant_id, month_start, hsn_code, tax_rate
WITH DATA;

CREATE UNIQUE INDEX IF NOT EXISTS uq_mvw_hsn_tax_distribution
    ON mvw_hsn_tax_distribution (tenant_id, month_start, hsn_code, tax_rate);

-- -----------------------------------------------------------------------------
-- 3. Daily GL summary
-- -----------------------------------------------------------------------------
DROP MATERIALIZED VIEW IF EXISTS mvw_daily_gl_summary CASCADE;
CREATE MATERIALIZED VIEW mvw_daily_gl_summary AS
SELECT
    v.tenant_id,
    v.voucher_date,
    l.account_id,
    a.code AS account_code,
    a.name AS account_name,
    a.account_type,
    COALESCE(SUM(l.debit), 0) AS debit_amount,
    COALESCE(SUM(l.credit), 0) AS credit_amount,
    COALESCE(SUM(l.debit - l.credit), 0) AS net_movement,
    COUNT(*) AS line_count,
    CURRENT_TIMESTAMP AS refreshed_at
FROM gl_voucher v
JOIN gl_voucher_line l ON l.voucher_id = v.id AND l.tenant_id = v.tenant_id
JOIN gl_account a ON a.id = l.account_id AND a.tenant_id = l.tenant_id
WHERE v.status = 'POSTED'
GROUP BY v.tenant_id, v.voucher_date, l.account_id, a.code, a.name, a.account_type
WITH DATA;

CREATE UNIQUE INDEX IF NOT EXISTS uq_mvw_daily_gl_summary
    ON mvw_daily_gl_summary (tenant_id, voucher_date, account_id);

-- -----------------------------------------------------------------------------
-- 4. Inventory valuation snapshot
-- -----------------------------------------------------------------------------
DROP MATERIALIZED VIEW IF EXISTS mvw_inventory_valuation_snapshot CASCADE;
CREATE MATERIALIZED VIEW mvw_inventory_valuation_snapshot AS
SELECT
    ib.tenant_id,
    CURRENT_DATE AS snapshot_date,
    ib.item_id,
    i.name AS item_name,
    ib.id AS batch_id,
    ib.batch_no,
    ib.expiry_date,
    COALESCE(ib.quantity, 0) AS quantity,
    COALESCE(i.ratio, 1) AS unit_ratio,
    COALESCE(ib.purchase_rate, 0) AS purchase_rate,
    COALESCE(ib.mrp, 0) AS mrp,
    (COALESCE(ib.quantity, 0)::numeric / NULLIF(COALESCE(i.ratio, 1), 0)) * COALESCE(ib.purchase_rate, 0) AS cost_value,
    (COALESCE(ib.quantity, 0)::numeric / NULLIF(COALESCE(i.ratio, 1), 0)) * COALESCE(ib.mrp, 0) AS mrp_value,
    CASE
        WHEN ib.expiry_date < CURRENT_DATE THEN 'EXPIRED'
        WHEN ib.expiry_date <= CURRENT_DATE + INTERVAL '90 days' THEN 'EXPIRING_SOON'
        ELSE 'OK'
    END AS expiry_bucket,
    CURRENT_TIMESTAMP AS refreshed_at
FROM item_batch ib
JOIN item i ON i.id = ib.item_id AND i.tenant_id = ib.tenant_id
WHERE COALESCE(ib.quantity, 0) > 0
WITH DATA;

CREATE UNIQUE INDEX IF NOT EXISTS uq_mvw_inventory_valuation_snapshot
    ON mvw_inventory_valuation_snapshot (tenant_id, snapshot_date, batch_id);

-- -----------------------------------------------------------------------------
-- 5. Incremental monthly account balance table
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS gl_account_balance_monthly (
    tenant_id       INTEGER NOT NULL,
    month_start     DATE NOT NULL,
    account_id      INTEGER NOT NULL,
    account_code    VARCHAR(30),
    account_name    VARCHAR(200),
    account_type    VARCHAR(20),
    debit_amount    NUMERIC(18,4) NOT NULL DEFAULT 0,
    credit_amount   NUMERIC(18,4) NOT NULL DEFAULT 0,
    net_movement    NUMERIC(18,4) NOT NULL DEFAULT 0,
    refreshed_at    TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (tenant_id, month_start, account_id)
);

CREATE OR REPLACE FUNCTION fn_refresh_gl_account_balance_monthly(p_month_start DATE DEFAULT NULL)
RETURNS INTEGER AS $$
DECLARE
    affected INTEGER;
BEGIN
    IF p_month_start IS NULL THEN
        DELETE FROM gl_account_balance_monthly;
        INSERT INTO gl_account_balance_monthly (
            tenant_id, month_start, account_id, account_code, account_name, account_type,
            debit_amount, credit_amount, net_movement, refreshed_at
        )
        SELECT
            tenant_id,
            date_trunc('month', voucher_date)::date,
            account_id,
            account_code,
            account_name,
            account_type,
            SUM(debit_amount),
            SUM(credit_amount),
            SUM(net_movement),
            CURRENT_TIMESTAMP
        FROM mvw_daily_gl_summary
        GROUP BY tenant_id, date_trunc('month', voucher_date)::date, account_id, account_code, account_name, account_type;
        GET DIAGNOSTICS affected = ROW_COUNT;
        RETURN affected;
    END IF;

    DELETE FROM gl_account_balance_monthly WHERE month_start = date_trunc('month', p_month_start)::date;
    INSERT INTO gl_account_balance_monthly (
        tenant_id, month_start, account_id, account_code, account_name, account_type,
        debit_amount, credit_amount, net_movement, refreshed_at
    )
    SELECT
        tenant_id,
        date_trunc('month', voucher_date)::date,
        account_id,
        account_code,
        account_name,
        account_type,
        SUM(debit_amount),
        SUM(credit_amount),
        SUM(net_movement),
        CURRENT_TIMESTAMP
    FROM mvw_daily_gl_summary
    WHERE voucher_date >= date_trunc('month', p_month_start)::date
      AND voucher_date < (date_trunc('month', p_month_start)::date + INTERVAL '1 month')
    GROUP BY tenant_id, date_trunc('month', voucher_date)::date, account_id, account_code, account_name, account_type;
    GET DIAGNOSTICS affected = ROW_COUNT;
    RETURN affected;
END;
$$ LANGUAGE plpgsql;

-- -----------------------------------------------------------------------------
-- 6. Fast dashboard: consumes pre-aggregates, not raw ledger tables.
-- -----------------------------------------------------------------------------
DROP MATERIALIZED VIEW IF EXISTS mvw_fast_dashboard CASCADE;
CREATE MATERIALIZED VIEW mvw_fast_dashboard AS
WITH tenants AS (
    SELECT DISTINCT tenant_id FROM app_user
    UNION
    SELECT DISTINCT tenant_id FROM item
),
current_month_sales AS (
    SELECT tenant_id, net_sales, gross_margin, margin_pct
    FROM mvw_monthly_sales_margin
    WHERE month_start = date_trunc('month', CURRENT_DATE)::date
),
inventory AS (
    SELECT
        tenant_id,
        COUNT(DISTINCT item_id) AS stocked_items,
        COALESCE(SUM(quantity), 0) AS stock_pieces,
        COALESCE(SUM(cost_value), 0) AS inventory_cost_value,
        COALESCE(SUM(mrp_value), 0) AS inventory_mrp_value,
        COUNT(*) FILTER (WHERE expiry_bucket = 'EXPIRED') AS expired_batches,
        COUNT(*) FILTER (WHERE expiry_bucket = 'EXPIRING_SOON') AS expiring_batches
    FROM mvw_inventory_valuation_snapshot
    WHERE snapshot_date = CURRENT_DATE
    GROUP BY tenant_id
),
gl_month AS (
    SELECT
        tenant_id,
        COALESCE(SUM(debit_amount), 0) AS month_debits,
        COALESCE(SUM(credit_amount), 0) AS month_credits
    FROM gl_account_balance_monthly
    WHERE month_start = date_trunc('month', CURRENT_DATE)::date
    GROUP BY tenant_id
),
hsn_month AS (
    SELECT tenant_id, COUNT(*) AS hsn_tax_buckets, COALESCE(SUM(total_tax), 0) AS hsn_total_tax
    FROM mvw_hsn_tax_distribution
    WHERE month_start = date_trunc('month', CURRENT_DATE)::date
    GROUP BY tenant_id
)
SELECT
    t.tenant_id,
    COALESCE(cms.net_sales, 0) AS month_net_sales,
    COALESCE(cms.gross_margin, 0) AS month_gross_margin,
    COALESCE(cms.margin_pct, 0) AS month_margin_pct,
    COALESCE(inv.stocked_items, 0) AS stocked_items,
    COALESCE(inv.stock_pieces, 0) AS stock_pieces,
    COALESCE(inv.inventory_cost_value, 0) AS inventory_cost_value,
    COALESCE(inv.inventory_mrp_value, 0) AS inventory_mrp_value,
    COALESCE(inv.expired_batches, 0) AS expired_batches,
    COALESCE(inv.expiring_batches, 0) AS expiring_batches,
    COALESCE(gl.month_debits, 0) AS month_debits,
    COALESCE(gl.month_credits, 0) AS month_credits,
    COALESCE(hsn.hsn_tax_buckets, 0) AS hsn_tax_buckets,
    COALESCE(hsn.hsn_total_tax, 0) AS hsn_total_tax,
    CURRENT_TIMESTAMP AS refreshed_at
FROM tenants t
LEFT JOIN current_month_sales cms ON cms.tenant_id = t.tenant_id
LEFT JOIN inventory inv ON inv.tenant_id = t.tenant_id
LEFT JOIN gl_month gl ON gl.tenant_id = t.tenant_id
LEFT JOIN hsn_month hsn ON hsn.tenant_id = t.tenant_id
WITH DATA;

CREATE UNIQUE INDEX IF NOT EXISTS uq_mvw_fast_dashboard
    ON mvw_fast_dashboard (tenant_id);

INSERT INTO report_refresh_state (report_name, refresh_status, updated_at)
VALUES
    ('mvw_monthly_sales_margin', 'READY', CURRENT_TIMESTAMP),
    ('mvw_hsn_tax_distribution', 'READY', CURRENT_TIMESTAMP),
    ('mvw_daily_gl_summary', 'READY', CURRENT_TIMESTAMP),
    ('mvw_inventory_valuation_snapshot', 'READY', CURRENT_TIMESTAMP),
    ('gl_account_balance_monthly', 'READY', CURRENT_TIMESTAMP),
    ('mvw_fast_dashboard', 'READY', CURRENT_TIMESTAMP)
ON CONFLICT (report_name) DO UPDATE
SET refresh_status = EXCLUDED.refresh_status,
    updated_at = CURRENT_TIMESTAMP;

-- -----------------------------------------------------------------------------
-- 7. Refresh orchestration. Cron-safe through advisory lock.
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_refresh_materialized_reporting_layer(p_concurrent BOOLEAN DEFAULT TRUE)
RETURNS TABLE(report_name TEXT, refreshed BOOLEAN, detail TEXT) AS $$
DECLARE
    got_lock BOOLEAN;
    use_concurrent BOOLEAN;
BEGIN
    got_lock := pg_try_advisory_lock(hashtext('arogyapos_reporting_refresh'));
    IF NOT got_lock THEN
        report_name := 'reporting_layer';
        refreshed := FALSE;
        detail := 'Refresh already running';
        RETURN NEXT;
        RETURN;
    END IF;

    use_concurrent := COALESCE(p_concurrent, TRUE);

    BEGIN
        EXECUTE 'REFRESH MATERIALIZED VIEW ' || CASE WHEN use_concurrent THEN 'CONCURRENTLY ' ELSE '' END || 'mvw_monthly_sales_margin';
        report_name := 'mvw_monthly_sales_margin'; refreshed := TRUE; detail := 'OK'; RETURN NEXT;

        EXECUTE 'REFRESH MATERIALIZED VIEW ' || CASE WHEN use_concurrent THEN 'CONCURRENTLY ' ELSE '' END || 'mvw_hsn_tax_distribution';
        report_name := 'mvw_hsn_tax_distribution'; refreshed := TRUE; detail := 'OK'; RETURN NEXT;

        EXECUTE 'REFRESH MATERIALIZED VIEW ' || CASE WHEN use_concurrent THEN 'CONCURRENTLY ' ELSE '' END || 'mvw_daily_gl_summary';
        report_name := 'mvw_daily_gl_summary'; refreshed := TRUE; detail := 'OK'; RETURN NEXT;

        PERFORM fn_refresh_gl_account_balance_monthly(NULL);
        report_name := 'gl_account_balance_monthly'; refreshed := TRUE; detail := 'incremental table rebuilt'; RETURN NEXT;

        EXECUTE 'REFRESH MATERIALIZED VIEW ' || CASE WHEN use_concurrent THEN 'CONCURRENTLY ' ELSE '' END || 'mvw_inventory_valuation_snapshot';
        report_name := 'mvw_inventory_valuation_snapshot'; refreshed := TRUE; detail := 'OK'; RETURN NEXT;

        EXECUTE 'REFRESH MATERIALIZED VIEW ' || CASE WHEN use_concurrent THEN 'CONCURRENTLY ' ELSE '' END || 'mvw_fast_dashboard';
        report_name := 'mvw_fast_dashboard'; refreshed := TRUE; detail := 'OK'; RETURN NEXT;

        UPDATE report_refresh_state
        SET last_full_refresh_at = CURRENT_TIMESTAMP,
            refresh_status = 'READY',
            last_error = NULL,
            updated_at = CURRENT_TIMESTAMP
        WHERE report_refresh_state.report_name IN (
            'mvw_monthly_sales_margin',
            'mvw_hsn_tax_distribution',
            'mvw_daily_gl_summary',
            'mvw_inventory_valuation_snapshot',
            'gl_account_balance_monthly',
            'mvw_fast_dashboard'
        );

        UPDATE report_refresh_queue
        SET status = 'DONE', completed_at = CURRENT_TIMESTAMP
        WHERE status = 'PENDING';
    EXCEPTION WHEN OTHERS THEN
        UPDATE report_refresh_state
        SET refresh_status = 'FAILED',
            last_error = SQLERRM,
            updated_at = CURRENT_TIMESTAMP;
        report_name := 'reporting_layer';
        refreshed := FALSE;
        detail := SQLERRM;
        RETURN NEXT;
    END;

    PERFORM pg_advisory_unlock(hashtext('arogyapos_reporting_refresh'));
EXCEPTION WHEN OTHERS THEN
    IF got_lock THEN
        PERFORM pg_advisory_unlock(hashtext('arogyapos_reporting_refresh'));
    END IF;
    RAISE;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_queue_report_refresh()
RETURNS TRIGGER AS $$
DECLARE
    t_id INTEGER;
    d DATE;
    payload JSONB;
BEGIN
    payload := to_jsonb(COALESCE(NEW, OLD));
    t_id := COALESCE(NULLIF(payload->>'tenant_id', '')::integer, 1);
    d := COALESCE(
        NULLIF(payload->>'invoice_date', '')::date,
        NULLIF(payload->>'return_date', '')::date,
        NULLIF(payload->>'voucher_date', '')::date,
        NULLIF(payload->>'expiry_date', '')::date,
        NULLIF(payload->>'created_at', '')::date,
        CURRENT_DATE
    );

    INSERT INTO report_refresh_queue (report_name, tenant_id, period_start, period_end, reason)
    VALUES ('reporting_layer', t_id, date_trunc('month', d)::date,
            (date_trunc('month', d)::date + INTERVAL '1 month - 1 day')::date,
            TG_TABLE_NAME || ':' || TG_OP);

    INSERT INTO report_refresh_state (report_name, last_requested_at, refresh_status, updated_at)
    VALUES ('reporting_layer', CURRENT_TIMESTAMP, 'STALE', CURRENT_TIMESTAMP)
    ON CONFLICT (report_name) DO UPDATE
    SET last_requested_at = CURRENT_TIMESTAMP,
        refresh_status = 'STALE',
        updated_at = CURRENT_TIMESTAMP;

    PERFORM pg_notify('report_refresh_requested', TG_TABLE_NAME || ':' || TG_OP);
    RETURN COALESCE(NEW, OLD);
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_queue_report_sales_invoice ON sales_invoice;
CREATE TRIGGER trg_queue_report_sales_invoice
    AFTER INSERT OR UPDATE ON sales_invoice
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();

DROP TRIGGER IF EXISTS trg_queue_report_sales_item ON sales_item;
CREATE TRIGGER trg_queue_report_sales_item
    AFTER INSERT OR UPDATE ON sales_item
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();

DROP TRIGGER IF EXISTS trg_queue_report_sales_return ON sales_return;
CREATE TRIGGER trg_queue_report_sales_return
    AFTER INSERT OR UPDATE ON sales_return
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();

DROP TRIGGER IF EXISTS trg_queue_report_sales_return_item ON sales_return_item;
CREATE TRIGGER trg_queue_report_sales_return_item
    AFTER INSERT OR UPDATE ON sales_return_item
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();

DROP TRIGGER IF EXISTS trg_queue_report_purchase_invoice ON purchase_invoice;
CREATE TRIGGER trg_queue_report_purchase_invoice
    AFTER INSERT OR UPDATE ON purchase_invoice
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();

DROP TRIGGER IF EXISTS trg_queue_report_purchase_item ON purchase_item;
CREATE TRIGGER trg_queue_report_purchase_item
    AFTER INSERT OR UPDATE ON purchase_item
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();

DROP TRIGGER IF EXISTS trg_queue_report_purchase_return ON purchase_return;
CREATE TRIGGER trg_queue_report_purchase_return
    AFTER INSERT OR UPDATE ON purchase_return
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();

DROP TRIGGER IF EXISTS trg_queue_report_purchase_return_item ON purchase_return_item;
CREATE TRIGGER trg_queue_report_purchase_return_item
    AFTER INSERT OR UPDATE ON purchase_return_item
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();

DROP TRIGGER IF EXISTS trg_queue_report_gl_voucher ON gl_voucher;
CREATE TRIGGER trg_queue_report_gl_voucher
    AFTER INSERT OR UPDATE ON gl_voucher
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();

DROP TRIGGER IF EXISTS trg_queue_report_gl_voucher_line ON gl_voucher_line;
CREATE TRIGGER trg_queue_report_gl_voucher_line
    AFTER INSERT OR UPDATE ON gl_voucher_line
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();

DROP TRIGGER IF EXISTS trg_queue_report_item ON item;
CREATE TRIGGER trg_queue_report_item
    AFTER INSERT OR UPDATE ON item
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();

DROP TRIGGER IF EXISTS trg_queue_report_item_batch ON item_batch;
CREATE TRIGGER trg_queue_report_item_batch
    AFTER INSERT OR UPDATE ON item_batch
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();

DROP TRIGGER IF EXISTS trg_queue_report_inventory_ledger ON inventory_ledger;
CREATE TRIGGER trg_queue_report_inventory_ledger
    AFTER INSERT OR UPDATE ON inventory_ledger
    FOR EACH ROW EXECUTE FUNCTION fn_queue_report_refresh();
