ALTER TABLE smart_procurement_draft
    ADD COLUMN IF NOT EXISTS request_key TEXT;

CREATE UNIQUE INDEX IF NOT EXISTS uq_smart_procurement_draft_request_key
    ON smart_procurement_draft (tenant_id, request_key)
    WHERE request_key IS NOT NULL;
