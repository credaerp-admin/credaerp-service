ALTER TABLE sales_invoice
    ADD COLUMN IF NOT EXISTS cash_received NUMERIC(18,2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS change_due NUMERIC(18,2) NOT NULL DEFAULT 0;

ALTER TABLE sales_invoice
    DROP CONSTRAINT IF EXISTS sales_invoice_cash_tender_nonnegative;

ALTER TABLE sales_invoice
    ADD CONSTRAINT sales_invoice_cash_tender_nonnegative
    CHECK (cash_received >= 0 AND change_due >= 0);
