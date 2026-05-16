-- Migration to add financial summary fields to day_closure table for enterprise-grade audit persistence.
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS sales_count INTEGER DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS sales_value DECIMAL(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS returns_count INTEGER DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS returns_value DECIMAL(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS total_cgst DECIMAL(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS total_sgst DECIMAL(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS total_igst DECIMAL(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS outstanding_receivables DECIMAL(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS outstanding_payables DECIMAL(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS gross_profit DECIMAL(12,2) DEFAULT 0;
