-- Migration for E-Invoice (IRN) Hardening
-- Adds lifecycle tracking and queuing support

ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS irn_status TEXT DEFAULT 'PENDING';
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS irn_error_msg TEXT;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS irn_retry_count INTEGER DEFAULT 0;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS last_retry_at TIMESTAMP;

-- Create index for the background queue processor
CREATE INDEX IF NOT EXISTS idx_sales_invoice_irn_status 
    ON sales_invoice(irn_status, tenant_id) 
    WHERE irn_status IN ('PENDING', 'FAILED');
