-- Prevent a desktop retry from creating a second official invoice for the
-- same assistant provisional request within a tenant.
ALTER TABLE sales_invoice
    ADD COLUMN IF NOT EXISTS assistant_request_id UUID;

CREATE UNIQUE INDEX IF NOT EXISTS uq_sales_invoice_assistant_request
    ON sales_invoice (tenant_id, assistant_request_id)
    WHERE assistant_request_id IS NOT NULL;

ALTER TABLE retail_assistant_bill
    ADD COLUMN IF NOT EXISTS cloud_acknowledged BOOLEAN NOT NULL DEFAULT FALSE;
