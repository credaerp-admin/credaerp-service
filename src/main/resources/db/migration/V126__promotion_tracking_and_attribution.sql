-- V126: Promotion priority/stackability & sales-side offer attribution tracking

ALTER TABLE promotion_offer
    ADD COLUMN IF NOT EXISTS priority INTEGER NOT NULL DEFAULT 0;

ALTER TABLE promotion_offer
    ADD COLUMN IF NOT EXISTS stackable BOOLEAN NOT NULL DEFAULT false;

ALTER TABLE sales_item
    ADD COLUMN IF NOT EXISTS promotion_offer_id INTEGER;

ALTER TABLE sales_item
    ADD COLUMN IF NOT EXISTS promotion_name VARCHAR(150);

ALTER TABLE sales_item
    ADD COLUMN IF NOT EXISTS flat_discount DECIMAL(12,2) NOT NULL DEFAULT 0;

ALTER TABLE sales_item
    ADD COLUMN IF NOT EXISTS promotion_discount_amount DECIMAL(12,2) NOT NULL DEFAULT 0;

ALTER TABLE sales_invoice
    ADD COLUMN IF NOT EXISTS applied_promotions_summary TEXT;

ALTER TABLE sales_invoice
    ADD COLUMN IF NOT EXISTS promo_discount_total DECIMAL(12,2) NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_sales_item_tenant_promo
    ON sales_item (tenant_id, promotion_offer_id)
    WHERE promotion_offer_id IS NOT NULL;
