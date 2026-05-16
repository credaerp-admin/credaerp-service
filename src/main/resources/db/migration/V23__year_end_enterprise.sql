-- V23: Enterprise-grade Financial Year End tables
-- Replaces the item-level snapshot with:
--   1. Batch-level FIFO-aware inventory snapshot
--   2. Customer / vendor ledger balance snapshot
--   3. GST annual digest (GSTR-9 ready)
-- Also hardens the existing financial_year_closure header.

-- ─────────────────────────────────────────────────────────────────────────────
-- 1. Harden the existing closure header
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS status VARCHAR(20) NOT NULL DEFAULT 'CLOSED';
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS fy_start_date DATE;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS fy_end_date DATE;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS total_customers_snapshot INTEGER DEFAULT 0;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS total_vendors_snapshot INTEGER DEFAULT 0;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS total_customer_outstanding DECIMAL(14,2) DEFAULT 0;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS total_vendor_outstanding DECIMAL(14,2) DEFAULT 0;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS annual_turnover DECIMAL(14,2) DEFAULT 0;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS reopened_at TIMESTAMP;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS reopened_by INTEGER REFERENCES app_user(id);
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS reopen_reason TEXT;

-- Fix quantity precision on existing closure item table (DECIMAL for loose-sale support)
ALTER TABLE financial_year_closure_item ALTER COLUMN quantity TYPE DECIMAL(12,2);

-- ─────────────────────────────────────────────────────────────────────────────
-- 2. Batch-level inventory snapshot (FIFO-aware, expiry-aware, reservation-aware)
-- ─────────────────────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS financial_year_closure_batch (
    id              BIGSERIAL PRIMARY KEY,
    closure_id      INTEGER REFERENCES financial_year_closure(id) ON DELETE CASCADE,
    item_id         INTEGER REFERENCES item(id),
    batch_id        INTEGER REFERENCES item_batch(id),
    batch_no        VARCHAR(100),
    expiry_date     DATE,
    quantity        DECIMAL(12,2) NOT NULL DEFAULT 0,
    purchase_rate   DECIMAL(10,2) DEFAULT 0,
    mrp             DECIMAL(10,2) DEFAULT 0,
    cost_value      DECIMAL(14,2) DEFAULT 0,  -- quantity * purchase_rate (FIFO layer)
    reserved_quantity   DECIMAL(12,2) DEFAULT 0,
    sellable_quantity   DECIMAL(12,2) DEFAULT 0,
    vendor_id       INTEGER,
    tenant_id       INTEGER DEFAULT 1,
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_fyc_batch_closure  ON financial_year_closure_batch(closure_id);
CREATE INDEX IF NOT EXISTS idx_fyc_batch_tenant   ON financial_year_closure_batch(tenant_id, item_id);

-- ─────────────────────────────────────────────────────────────────────────────
-- 3. Customer / vendor ledger balance snapshot
-- ─────────────────────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS financial_year_closure_balance (
    id              SERIAL PRIMARY KEY,
    closure_id      INTEGER REFERENCES financial_year_closure(id) ON DELETE CASCADE,
    entity_type     VARCHAR(20) NOT NULL,          -- 'CUSTOMER' or 'VENDOR'
    entity_id       INTEGER NOT NULL,
    entity_name     VARCHAR(200),
    opening_balance DECIMAL(12,2) DEFAULT 0,       -- balance at FY start
    closing_balance DECIMAL(12,2) DEFAULT 0,       -- balance at FY end (carried forward)
    credit_balance  DECIMAL(12,2) DEFAULT 0,
    tenant_id       INTEGER DEFAULT 1
);
CREATE INDEX IF NOT EXISTS idx_fyc_balance_closure ON financial_year_closure_balance(closure_id);
CREATE INDEX IF NOT EXISTS idx_fyc_balance_entity  ON financial_year_closure_balance(closure_id, entity_type);

-- ─────────────────────────────────────────────────────────────────────────────
-- 4. GST annual digest (GSTR-9 ready)
-- ─────────────────────────────────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS financial_year_closure_gst (
    id                      SERIAL PRIMARY KEY,
    closure_id              INTEGER REFERENCES financial_year_closure(id) ON DELETE CASCADE,
    total_sales_taxable     DECIMAL(14,2) DEFAULT 0,
    total_sales_cgst        DECIMAL(14,2) DEFAULT 0,
    total_sales_sgst        DECIMAL(14,2) DEFAULT 0,
    total_sales_igst        DECIMAL(14,2) DEFAULT 0,
    total_sales_net         DECIMAL(14,2) DEFAULT 0,
    total_purchase_taxable  DECIMAL(14,2) DEFAULT 0,
    total_purchase_cgst     DECIMAL(14,2) DEFAULT 0,
    total_purchase_sgst     DECIMAL(14,2) DEFAULT 0,
    total_purchase_igst     DECIMAL(14,2) DEFAULT 0,
    total_purchase_net      DECIMAL(14,2) DEFAULT 0,
    total_sales_returns     DECIMAL(14,2) DEFAULT 0,
    total_purchase_returns  DECIMAL(14,2) DEFAULT 0,
    annual_turnover         DECIMAL(14,2) DEFAULT 0,
    itc_claimed             DECIMAL(14,2) DEFAULT 0,
    itc_available           DECIMAL(14,2) DEFAULT 0,
    invoice_count           INTEGER DEFAULT 0,
    return_count            INTEGER DEFAULT 0,
    tenant_id               INTEGER DEFAULT 1
);
CREATE INDEX IF NOT EXISTS idx_fyc_gst_closure ON financial_year_closure_gst(closure_id);
