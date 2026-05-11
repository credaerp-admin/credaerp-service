-- Add amendment tracking columns for GSTR-1 compliance
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS is_amendment BOOLEAN DEFAULT FALSE;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS original_invoice_no VARCHAR(100);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS original_invoice_date DATE;

ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS is_amendment BOOLEAN DEFAULT FALSE;
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS original_invoice_no VARCHAR(100);
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS original_invoice_date DATE;
