ALTER TABLE smart_procurement_draft
    ADD COLUMN IF NOT EXISTS source_storage_path TEXT,
    ADD COLUMN IF NOT EXISTS source_document_hash VARCHAR(64);

CREATE INDEX IF NOT EXISTS idx_smart_procurement_draft_source_hash
    ON smart_procurement_draft (tenant_id, source_document_hash)
    WHERE source_document_hash IS NOT NULL;
