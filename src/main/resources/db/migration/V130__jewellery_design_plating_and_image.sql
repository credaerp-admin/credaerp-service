-- Phase 3 (Jewellery Retail/Wholesale Readiness): Item thumbnail image path + Design/Style Code index
ALTER TABLE item ADD COLUMN IF NOT EXISTS image_path VARCHAR(500);
CREATE INDEX IF NOT EXISTS idx_item_tenant_style_code ON item(tenant_id, style_code);
