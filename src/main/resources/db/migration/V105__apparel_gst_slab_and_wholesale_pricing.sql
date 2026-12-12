-- V105: Apparel Configurable GST Slab and Wholesale Pricing Tiers
-- Adds configurable slab parameters to company_settings for apparel/clothing vertical
-- Adds wholesale_rate to item and item_variant
-- Adds customer_type to customer (RETAIL vs WHOLESALE)

-- 1. Company Settings: Apparel Dynamic GST Slab
ALTER TABLE company_settings
    ADD COLUMN IF NOT EXISTS apparel_gst_slab_enabled BOOLEAN DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS apparel_slab_threshold NUMERIC(12,2) DEFAULT 2500.00,
    ADD COLUMN IF NOT EXISTS apparel_lower_tax_percent NUMERIC(5,2) DEFAULT 5.00,
    ADD COLUMN IF NOT EXISTS apparel_higher_tax_percent NUMERIC(5,2) DEFAULT 18.00;

-- 2. Item Master & Variant: Wholesale Rate
ALTER TABLE item
    ADD COLUMN IF NOT EXISTS wholesale_rate NUMERIC(15,2) DEFAULT NULL;

ALTER TABLE item_variant
    ADD COLUMN IF NOT EXISTS wholesale_rate NUMERIC(15,2) DEFAULT NULL;

-- 3. Customer: Customer Type / Pricing Tier
ALTER TABLE customer
    ADD COLUMN IF NOT EXISTS customer_type VARCHAR(20) DEFAULT 'RETAIL';

CREATE INDEX IF NOT EXISTS idx_customer_tenant_type ON customer (tenant_id, customer_type);
