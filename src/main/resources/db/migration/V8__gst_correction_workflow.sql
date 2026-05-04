-- Migration: GST Correction Workflow
-- Version: P0_008

-- Table for tracking GST validation issues
CREATE TABLE IF NOT EXISTS gst_validation_issue (
    id SERIAL PRIMARY KEY,
    issue_type VARCHAR(50) NOT NULL, -- e.g., 'MISSING_IN_2B', 'GSTIN_MISMATCH', 'WRONG_TAX_TYPE'
    severity VARCHAR(20) NOT NULL,   -- 'ERROR', 'WARNING'
    invoice_type VARCHAR(20),       -- 'SALE', 'PURCHASE'
    invoice_id INTEGER,
    reference_no VARCHAR(50),
    message TEXT NOT NULL,
    status VARCHAR(20) DEFAULT 'OPEN', -- 'OPEN', 'RESOLVED', 'IGNORED'
    tax_period VARCHAR(7) NOT NULL,    -- 'YYYY-MM'
    tenant_id INTEGER NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    resolved_at TIMESTAMP,
    resolved_by INTEGER
);

-- Audit trail for correction actions
CREATE TABLE IF NOT EXISTS gst_correction_action (
    id SERIAL PRIMARY KEY,
    issue_id INTEGER REFERENCES gst_validation_issue(id),
    action_taken VARCHAR(100) NOT NULL,
    old_value TEXT,
    new_value TEXT,
    user_id INTEGER,
    tenant_id INTEGER,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Update purchase_invoice to track ITC claim state
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS itc_claim_status VARCHAR(20) DEFAULT 'PENDING'; 
-- PENDING (Initial), CLAIMED (in 3B), DEFERRED (for next month), IGNORED (not claimable)

CREATE INDEX IF NOT EXISTS idx_gst_issue_period ON gst_validation_issue(tax_period, tenant_id);
CREATE INDEX IF NOT EXISTS idx_gst_issue_invoice ON gst_validation_issue(invoice_id, invoice_type);
