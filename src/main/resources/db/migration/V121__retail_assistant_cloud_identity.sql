-- One generated cloud namespace per CredaERP installation/store.
-- This is deliberately separate from the local integer tenant_id. A shared
-- Firebase project must never use a predictable or user-entered tenant key.
CREATE TABLE IF NOT EXISTS retail_assistant_cloud_identity (
    id BIGSERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL,
    cloud_tenant_key UUID NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    rotated_at TIMESTAMP,
    CONSTRAINT uq_retail_assistant_cloud_identity_tenant UNIQUE (tenant_id),
    CONSTRAINT uq_retail_assistant_cloud_identity_key UNIQUE (cloud_tenant_key),
    CONSTRAINT chk_retail_assistant_cloud_identity_status CHECK (status IN ('ACTIVE','REVOKED'))
);

CREATE INDEX IF NOT EXISTS idx_retail_assistant_cloud_identity_active
    ON retail_assistant_cloud_identity (tenant_id, status);

ALTER TABLE retail_assistant_bill
    ADD COLUMN IF NOT EXISTS cloud_tenant_key UUID;

CREATE INDEX IF NOT EXISTS idx_retail_assistant_bill_cloud_scope
    ON retail_assistant_bill (cloud_tenant_key, status, captured_at, id);
