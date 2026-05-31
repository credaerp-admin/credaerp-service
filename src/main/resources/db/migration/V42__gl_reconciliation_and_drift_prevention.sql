-- =============================================================================
-- V42: GL Reconciliation & Drift Prevention
-- Implements database views and indexing to eliminate silent accounting drift:
--   1. Adds blocker_escalated status column to lock persistent failure loops.
--   2. Adds high-performance index overlays for active scans.
--   3. Defines reconciliation view comparing operational amounts vs double-entry GL ledger balances.
-- =============================================================================

-- 1. GL Posting Failure Escalation Support
ALTER TABLE gl_posting_failure ADD COLUMN IF NOT EXISTS blocker_escalated BOOLEAN DEFAULT FALSE;

COMMENT ON COLUMN gl_posting_failure.blocker_escalated IS
    'Flagged true when retry limits (5 attempts) are exceeded, locking the record for operator intervention.';

-- 2. Performance Indexing for Cross-Module Outer Joins & Reconciliation Scan
CREATE INDEX IF NOT EXISTS idx_gl_voucher_source_module_id 
    ON gl_voucher(tenant_id, source_module, source_id);

CREATE INDEX IF NOT EXISTS idx_gl_posting_failure_lookup
    ON gl_posting_failure(tenant_id, source_module, source_id, resolved);

-- 3. Dynamic Reconciliation View for Real-Time Financial Integrity Audits
-- Compares operational transaction documents (Header Net) against GL Voucher totals
CREATE OR REPLACE VIEW v_gl_operational_recon AS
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
) gl ON vp.id = gl.source_id AND vp.tenant_id = gl.tenant_id;
