-- Migration: Add missing gst_2b_import table for GSTR-3B reporting
-- Version: P0_013

CREATE TABLE IF NOT EXISTS gst_2b_import (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER DEFAULT 1,
    gstin VARCHAR(20),
    supplier_gstin VARCHAR(20),
    invoice_no VARCHAR(50),
    invoice_date DATE,
    taxable_value DECIMAL(12,2) DEFAULT 0,
    cgst DECIMAL(12,2) DEFAULT 0,
    sgst DECIMAL(12,2) DEFAULT 0,
    igst DECIMAL(12,2) DEFAULT 0,
    source_json TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_gst_2b_import_inv_supp ON gst_2b_import(invoice_no, supplier_gstin);
CREATE INDEX IF NOT EXISTS idx_gst_2b_import_tenant_period ON gst_2b_import(tenant_id, invoice_date);
