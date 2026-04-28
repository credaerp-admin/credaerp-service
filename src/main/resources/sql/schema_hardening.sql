-- Database Migration: Post-Certification Hardening
-- Module 1: GSTR-2B Reconciliation
CREATE TABLE IF NOT EXISTS gst_2b_import (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL,
    gstin VARCHAR(15),
    supplier_gstin VARCHAR(15),
    invoice_no VARCHAR(50),
    invoice_date DATE,
    taxable_value DECIMAL(18,2),
    cgst DECIMAL(18,2),
    sgst DECIMAL(18,2),
    igst DECIMAL(18,2),
    source_json TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_gst_2b_import_tenant_gstin ON gst_2b_import (tenant_id, supplier_gstin, invoice_no);

-- Module 4: Audit Trail
CREATE TABLE IF NOT EXISTS audit_log (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL,
    action VARCHAR(50), -- INSERT, UPDATE, DELETE, LOCK
    entity VARCHAR(50), -- SaleInvoice, PurchaseInvoice, etc.
    entity_id VARCHAR(50),
    old_value TEXT,
    new_value TEXT,
    user_name VARCHAR(100),
    timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_audit_log_tenant_timestamp ON audit_log (tenant_id, timestamp);

-- Module 3: Period Locking (Additive change)
ALTER TABLE gst_filing_period ADD COLUMN IF NOT EXISTS status VARCHAR(20) DEFAULT 'OPEN';
ALTER TABLE gst_filing_period ADD COLUMN IF NOT EXISTS locked_at TIMESTAMP;

-- Ensure transaction tables have locked column (already supported in DAO but let's be sure)
DO $$ 
BEGIN 
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name='sales_invoice' AND column_name='locked') THEN
        ALTER TABLE sales_invoice ADD COLUMN locked BOOLEAN DEFAULT FALSE;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name='purchase_invoice' AND column_name='locked') THEN
        ALTER TABLE purchase_invoice ADD COLUMN locked BOOLEAN DEFAULT FALSE;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name='sales_return' AND column_name='locked') THEN
        ALTER TABLE sales_return ADD COLUMN locked BOOLEAN DEFAULT FALSE;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_name='purchase_return' AND column_name='locked') THEN
        ALTER TABLE purchase_return ADD COLUMN locked BOOLEAN DEFAULT FALSE;
    END IF;
END $$;
