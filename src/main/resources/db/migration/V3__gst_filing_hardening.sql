-- Migration for GST Filing Hardening
-- Adds snapshot storage and transaction locking

CREATE TABLE IF NOT EXISTS gst_return_snapshot (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    gstin TEXT NOT NULL,
    period TEXT NOT NULL, -- Format: MMYYYY
    type TEXT NOT NULL, -- GSTR1, GSTR3B
    json_data TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'DRAFT', -- DRAFT, FILED
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Add locking columns to transaction tables
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS locked BOOLEAN DEFAULT FALSE;
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS locked BOOLEAN DEFAULT FALSE;
ALTER TABLE sales_return ADD COLUMN IF NOT EXISTS locked BOOLEAN DEFAULT FALSE;
ALTER TABLE purchase_return ADD COLUMN IF NOT EXISTS locked BOOLEAN DEFAULT FALSE;
