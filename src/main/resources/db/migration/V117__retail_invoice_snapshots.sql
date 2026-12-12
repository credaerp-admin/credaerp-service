-- V117: Persist retail presentation/commercial snapshots on sales invoices.
-- Defaults preserve existing pharmacy and legacy invoice behavior.
ALTER TABLE sales_invoice
    ADD COLUMN IF NOT EXISTS billing_mode VARCHAR(20) NOT NULL DEFAULT 'NORMAL';

ALTER TABLE sales_invoice
    ADD COLUMN IF NOT EXISTS sales_channel VARCHAR(20) NOT NULL DEFAULT 'RETAIL';

ALTER TABLE sales_invoice
    ADD COLUMN IF NOT EXISTS credit_due_date DATE;

CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_channel_date
    ON sales_invoice (tenant_id, sales_channel, invoice_date);

CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_due_date
    ON sales_invoice (tenant_id, credit_due_date)
    WHERE credit_due_date IS NOT NULL AND UPPER(COALESCE(status, 'ACTIVE')) = 'ACTIVE';
