-- Migration to include reserved stock tracking in day closure snapshots.
-- This ensures that auditors can distinguish between physical stock and sellable stock.

ALTER TABLE day_closure_stock_snapshot ADD COLUMN IF NOT EXISTS reserved_quantity DECIMAL(12,2) DEFAULT 0;
ALTER TABLE day_closure_stock_snapshot ADD COLUMN IF NOT EXISTS sellable_quantity DECIMAL(12,2) DEFAULT 0;
