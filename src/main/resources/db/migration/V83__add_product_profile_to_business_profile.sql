ALTER TABLE business_profile ADD COLUMN IF NOT EXISTS product_key VARCHAR(40) NOT NULL DEFAULT 'CREDERP';
CREATE INDEX IF NOT EXISTS idx_business_profile_tenant_product ON business_profile(tenant_id, product_key);
