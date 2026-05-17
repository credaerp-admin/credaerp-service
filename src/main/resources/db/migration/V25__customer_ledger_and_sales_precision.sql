-- V25: Sales Precision and Customer Ledger
-- Enterprise-grade hardening for high-volume retail/pharma

-- Pre-migration: Drop dependent views
DROP MATERIALIZED VIEW IF EXISTS mvw_dashboard_stats CASCADE;
DROP VIEW IF EXISTS v_sales_profit CASCADE;

-- 1. Increase precision for Sales Invoice items
ALTER TABLE sales_item ALTER COLUMN taxable_value TYPE numeric(18,4);
ALTER TABLE sales_item ALTER COLUMN tax_amount TYPE numeric(18,4);
ALTER TABLE sales_item ALTER COLUMN cgst_amount TYPE numeric(18,4);
ALTER TABLE sales_item ALTER COLUMN sgst_amount TYPE numeric(18,4);
ALTER TABLE sales_item ALTER COLUMN igst_amount TYPE numeric(18,4);
ALTER TABLE sales_item ALTER COLUMN net_amount TYPE numeric(18,4);

-- 2. Increase precision for Sales Return items
ALTER TABLE sales_return_item ALTER COLUMN taxable_value TYPE numeric(18,4);
ALTER TABLE sales_return_item ALTER COLUMN tax_amount TYPE numeric(18,4);
ALTER TABLE sales_return_item ALTER COLUMN cgst_amount TYPE numeric(18,4);
ALTER TABLE sales_return_item ALTER COLUMN sgst_amount TYPE numeric(18,4);
ALTER TABLE sales_return_item ALTER COLUMN igst_amount TYPE numeric(18,4);
ALTER TABLE sales_return_item ALTER COLUMN net_amount TYPE numeric(18,4);

-- 3. Increase precision for Header values
ALTER TABLE sales_invoice ALTER COLUMN total_amount TYPE numeric(18,4);
ALTER TABLE sales_invoice ALTER COLUMN taxable_amount TYPE numeric(18,4);
ALTER TABLE sales_invoice ALTER COLUMN tax_amount TYPE numeric(18,4);
ALTER TABLE sales_invoice ALTER COLUMN cgst_amount TYPE numeric(18,4);
ALTER TABLE sales_invoice ALTER COLUMN sgst_amount TYPE numeric(18,4);
ALTER TABLE sales_invoice ALTER COLUMN igst_amount TYPE numeric(18,4);
ALTER TABLE sales_invoice ALTER COLUMN net_amount TYPE numeric(18,4);
ALTER TABLE sales_invoice ALTER COLUMN balance_amount TYPE numeric(18,4);
ALTER TABLE sales_invoice ALTER COLUMN paid_amount TYPE numeric(18,4);

ALTER TABLE sales_return ALTER COLUMN total_amount TYPE numeric(18,4);
ALTER TABLE sales_return ALTER COLUMN tax_amount TYPE numeric(18,4);
ALTER TABLE sales_return ALTER COLUMN cgst_amount TYPE numeric(18,4);
ALTER TABLE sales_return ALTER COLUMN sgst_amount TYPE numeric(18,4);
ALTER TABLE sales_return ALTER COLUMN igst_amount TYPE numeric(18,4);
ALTER TABLE sales_return ALTER COLUMN net_amount TYPE numeric(18,4);
ALTER TABLE sales_return ALTER COLUMN redeemable_amount TYPE numeric(18,4);
ALTER TABLE sales_return ALTER COLUMN refund_amount TYPE numeric(18,4);

-- 4. Create Customer Ledger table (Single Source of Truth)
-- Using IF NOT EXISTS because V25 might have partially run
CREATE TABLE IF NOT EXISTS customer_ledger (
    id SERIAL PRIMARY KEY,
    customer_id INTEGER NOT NULL REFERENCES customer(id),
    transaction_date DATE NOT NULL DEFAULT CURRENT_DATE,
    transaction_type VARCHAR(50) NOT NULL, -- SALE, SALE_RETURN, PAYMENT, ADJUSTMENT, OPENING_BALANCE
    reference_id INTEGER, -- invoice_id, return_id, payment_id
    reference_no VARCHAR(50), -- invoice_no, return_no, receipt_no
    debit_amount NUMERIC(18,4) NOT NULL DEFAULT 0, -- Increases receivable
    credit_amount NUMERIC(18,4) NOT NULL DEFAULT 0, -- Decreases receivable
    running_balance NUMERIC(18,4) NOT NULL DEFAULT 0,
    notes TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    tenant_id INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX IF NOT EXISTS idx_customer_ledger_customer ON customer_ledger(customer_id);
CREATE INDEX IF NOT EXISTS idx_customer_ledger_date ON customer_ledger(transaction_date);
CREATE INDEX IF NOT EXISTS idx_customer_ledger_tenant ON customer_ledger(tenant_id);

-- 5. Add Landing Cost to sales_item for high-precision profit reporting
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name='sales_item' AND column_name='purchase_rate_at_sale') THEN
        ALTER TABLE sales_item ADD COLUMN purchase_rate_at_sale NUMERIC(18,4);
    END IF;
END $$;
