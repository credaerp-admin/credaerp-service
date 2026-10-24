-- =============================================================================
-- V92: Cash Movement & Drawer Withdrawal Tracking
-- Supports end-to-end audit tracking of cash drawer withdrawals (Bank Deposits,
-- Owner Drawings, Petty Expenses, Safe Drops) and float additions without financial drift.
-- =============================================================================

-- 1. GL Account Templates for Cash Movements
INSERT INTO gl_account_template (code, name, account_type)
VALUES 
    ('OWNER_DRAWINGS', 'Owner Drawings / Capital Withdrawal', 'EQUITY'),
    ('PETTY_EXPENSES', 'Petty & Shop Expenses', 'EXPENSE'),
    ('SAFE_CASH', 'Vault / Safe Cash', 'ASSET')
ON CONFLICT (code) DO UPDATE
SET name = EXCLUDED.name,
    account_type = EXCLUDED.account_type;

-- Seed new accounts for all existing tenants
DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM gl_account WHERE tenant_id IS NOT NULL
    LOOP
        PERFORM set_config('app.tenant_id', t_id::text, true);

        INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
        VALUES 
            (t_id, 'OWNER_DRAWINGS', 'Owner Drawings / Capital Withdrawal', 'EQUITY', TRUE),
            (t_id, 'PETTY_EXPENSES', 'Petty & Shop Expenses', 'EXPENSE', TRUE),
            (t_id, 'SAFE_CASH', 'Vault / Safe Cash', 'ASSET', TRUE)
        ON CONFLICT (tenant_id, code) DO NOTHING;
    END LOOP;

    IF NOT EXISTS (SELECT 1 FROM gl_account WHERE tenant_id = 1 AND code = 'OWNER_DRAWINGS') THEN
        PERFORM set_config('app.tenant_id', '1', true);
        INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
        VALUES 
            (1, 'OWNER_DRAWINGS', 'Owner Drawings / Capital Withdrawal', 'EQUITY', TRUE),
            (1, 'PETTY_EXPENSES', 'Petty & Shop Expenses', 'EXPENSE', TRUE),
            (1, 'SAFE_CASH', 'Vault / Safe Cash', 'ASSET', TRUE)
        ON CONFLICT (tenant_id, code) DO NOTHING;
    END IF;
END;
$$ LANGUAGE plpgsql;

-- 2. Cash Movement Table
CREATE TABLE IF NOT EXISTS cash_movement (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    movement_no VARCHAR(50) NOT NULL,
    movement_type VARCHAR(20) NOT NULL, -- 'CASH_OUT' (withdrawal/payout), 'CASH_IN' (float/deposit)
    category VARCHAR(50) NOT NULL,      -- 'BANK_DEPOSIT', 'OWNER_DRAWING', 'PETTY_EXPENSE', 'SAFE_DROP', 'OTHER'
    amount NUMERIC(12,2) NOT NULL,
    recipient_name VARCHAR(150),
    reason TEXT,
    performed_by INTEGER REFERENCES app_user(id),
    movement_date DATE NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    terminal_id VARCHAR(50),
    day_closure_id INTEGER REFERENCES day_closure(id),
    CONSTRAINT chk_cash_movement_amount CHECK (amount > 0),
    CONSTRAINT chk_cash_movement_type CHECK (movement_type IN ('CASH_OUT', 'CASH_IN')),
    CONSTRAINT uq_cash_movement_tenant_no UNIQUE (tenant_id, movement_no)
);

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns 
        WHERE table_name = 'cash_movement' AND column_name = 'id' AND data_type = 'bigint'
    ) THEN
        ALTER TABLE cash_movement ALTER COLUMN id TYPE INTEGER;
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_cash_movement_date_tenant 
    ON cash_movement(tenant_id, movement_date);
CREATE INDEX IF NOT EXISTS idx_cash_movement_created_tenant 
    ON cash_movement(tenant_id, created_at);

-- 3. Add Tracking Columns to Day Closure
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS cash_withdrawn NUMERIC(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS cash_in NUMERIC(12,2) DEFAULT 0;

-- 4. Update GL Operational Reconciliation View
DROP VIEW IF EXISTS v_gl_operational_recon CASCADE;

CREATE VIEW v_gl_operational_recon AS
SELECT 
    'SALE' AS module,
    s.tenant_id,
    s.id AS source_id,
    s.invoice_no AS reference_no,
    s.invoice_date::date AS transaction_date,
    s.net_amount AS operational_amount,
    COALESCE(gl.gl_amount, 0) AS gl_amount,
    s.net_amount - COALESCE(gl.gl_amount, 0) AS variance
FROM sales_invoice s
LEFT JOIN (
    SELECT v.tenant_id, v.source_id, SUM(vl.debit) AS gl_amount
    FROM gl_voucher v
    JOIN gl_voucher_line vl ON v.id = vl.voucher_id
    WHERE v.source_module = 'SALE' AND v.status = 'POSTED'
    GROUP BY v.tenant_id, v.source_id
) gl ON s.id = gl.source_id AND s.tenant_id = gl.tenant_id
WHERE s.status IS NULL OR s.status != 'Cancelled'

UNION ALL

SELECT 
    'SALE_RETURN' AS module,
    sr.tenant_id,
    sr.id AS source_id,
    sr.return_no AS reference_no,
    sr.return_date::date AS transaction_date,
    sr.net_amount AS operational_amount,
    COALESCE(gl.gl_amount, 0) AS gl_amount,
    sr.net_amount - COALESCE(gl.gl_amount, 0) AS variance
FROM sales_return sr
LEFT JOIN (
    SELECT v.tenant_id, v.source_id, SUM(vl.credit) AS gl_amount
    FROM gl_voucher v
    JOIN gl_voucher_line vl ON v.id = vl.voucher_id
    WHERE v.source_module = 'SALE_RETURN' AND v.status = 'POSTED'
    GROUP BY v.tenant_id, v.source_id
) gl ON sr.id = gl.source_id AND sr.tenant_id = gl.tenant_id

UNION ALL

SELECT 
    'PURCHASE' AS module,
    p.tenant_id,
    p.id AS source_id,
    p.invoice_no AS reference_no,
    p.invoice_date AS transaction_date,
    p.net_amount AS operational_amount,
    COALESCE(gl.gl_amount, 0) AS gl_amount,
    p.net_amount - COALESCE(gl.gl_amount, 0) AS variance
FROM purchase_invoice p
LEFT JOIN (
    SELECT v.tenant_id, v.source_id, SUM(vl.debit) AS gl_amount
    FROM gl_voucher v
    JOIN gl_voucher_line vl ON v.id = vl.voucher_id
    WHERE v.source_module = 'PURCHASE' AND v.status = 'POSTED'
    GROUP BY v.tenant_id, v.source_id
) gl ON p.id = gl.source_id AND p.tenant_id = gl.tenant_id

UNION ALL

SELECT 
    'PURCHASE_RETURN' AS module,
    pr.tenant_id,
    pr.id AS source_id,
    pr.return_no AS reference_no,
    pr.return_date::date AS transaction_date,
    pr.net_amount AS operational_amount,
    COALESCE(gl.gl_amount, 0) AS gl_amount,
    pr.net_amount - COALESCE(gl.gl_amount, 0) AS variance
FROM purchase_return pr
LEFT JOIN (
    SELECT v.tenant_id, v.source_id, SUM(vl.credit) AS gl_amount
    FROM gl_voucher v
    JOIN gl_voucher_line vl ON v.id = vl.voucher_id
    WHERE v.source_module = 'PURCHASE_RETURN' AND v.status = 'POSTED'
    GROUP BY v.tenant_id, v.source_id
) gl ON pr.id = gl.source_id AND pr.tenant_id = gl.tenant_id

UNION ALL

SELECT 
    'CUSTOMER_PAYMENT' AS module,
    cp.tenant_id,
    cp.id AS source_id,
    cp.receipt_no AS reference_no,
    cp.payment_date AS transaction_date,
    cp.amount AS operational_amount,
    COALESCE(gl.gl_amount, 0) AS gl_amount,
    cp.amount - COALESCE(gl.gl_amount, 0) AS variance
FROM customer_payment cp
LEFT JOIN (
    SELECT v.tenant_id, v.source_id, SUM(vl.debit) AS gl_amount
    FROM gl_voucher v
    JOIN gl_voucher_line vl ON v.id = vl.voucher_id
    WHERE v.source_module = 'CUSTOMER_PAYMENT' AND v.status = 'POSTED'
    GROUP BY v.tenant_id, v.source_id
) gl ON cp.id = gl.source_id AND cp.tenant_id = gl.tenant_id

UNION ALL

SELECT 
    'VENDOR_PAYMENT' AS module,
    vp.tenant_id,
    vp.id AS source_id,
    CAST(vp.id AS VARCHAR) AS reference_no,
    vp.payment_date AS transaction_date,
    vp.amount AS operational_amount,
    COALESCE(gl.gl_amount, 0) AS gl_amount,
    vp.amount - COALESCE(gl.gl_amount, 0) AS variance
FROM vendor_payment vp
LEFT JOIN (
    SELECT v.tenant_id, v.source_id, SUM(vl.credit) AS gl_amount
    FROM gl_voucher v
    JOIN gl_voucher_line vl ON v.id = vl.voucher_id
    WHERE v.source_module = 'VENDOR_PAYMENT' AND v.status = 'POSTED'
    GROUP BY v.tenant_id, v.source_id
) gl ON vp.id = gl.source_id AND vp.tenant_id = gl.tenant_id

UNION ALL

SELECT 
    'CASH_MOVEMENT' AS module,
    cm.tenant_id,
    CAST(cm.id AS INTEGER) AS source_id,
    cm.movement_no AS reference_no,
    cm.movement_date AS transaction_date,
    cm.amount AS operational_amount,
    COALESCE(gl.gl_amount, 0) AS gl_amount,
    cm.amount - COALESCE(gl.gl_amount, 0) AS variance
FROM cash_movement cm
LEFT JOIN (
    SELECT v.tenant_id, v.source_id, SUM(vl.credit) AS gl_amount
    FROM gl_voucher v
    JOIN gl_voucher_line vl ON v.id = vl.voucher_id
    WHERE v.source_module = 'CASH_MOVEMENT' AND v.status = 'POSTED'
    GROUP BY v.tenant_id, v.source_id
) gl ON CAST(cm.id AS INTEGER) = gl.source_id AND cm.tenant_id = gl.tenant_id;
