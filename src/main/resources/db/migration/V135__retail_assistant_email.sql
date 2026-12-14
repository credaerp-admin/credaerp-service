ALTER TABLE retail_assistant_bill
    ADD COLUMN IF NOT EXISTS assistant_email VARCHAR(254);

CREATE INDEX IF NOT EXISTS idx_retail_assistant_bill_assistant
    ON retail_assistant_bill (tenant_id, assistant_user_id, captured_at DESC);
