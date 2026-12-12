-- Add optional variant tracking to advance_order_item for Retail / Clothing pre-orders.
-- Nullable so existing Pharmacy advance orders remain 100% unaffected.
ALTER TABLE advance_order_item ADD COLUMN IF NOT EXISTS variant_id INTEGER;
ALTER TABLE advance_order_item ADD COLUMN IF NOT EXISTS variant_name VARCHAR(120);
