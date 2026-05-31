-- V37: Historical Inventory Valuation Architecture
-- Implements Hybrid Snapshot + Ledger Reconstruction for reproducible historical valuation.

-- 1. Enhance inventory_ledger to track exact cost at transaction time
ALTER TABLE inventory_ledger 
ADD COLUMN IF NOT EXISTS unit_cost DECIMAL(12,2) DEFAULT 0,
ADD COLUMN IF NOT EXISTS total_value DECIMAL(14,2) DEFAULT 0;

-- 2. Enhance item table to track global Weighted Average Cost (WAC)
ALTER TABLE item 
ADD COLUMN IF NOT EXISTS weighted_average_cost DECIMAL(12,2) DEFAULT 0;

-- 3. Optimize Day Closure Snapshots to store value as well as quantity
ALTER TABLE day_closure_stock_snapshot
ADD COLUMN IF NOT EXISTS purchase_rate DECIMAL(12,2) DEFAULT 0,
ADD COLUMN IF NOT EXISTS total_cost_value DECIMAL(14,2) DEFAULT 0;

-- 4. Add performance indexes for rapid point-in-time ledger summation
CREATE INDEX IF NOT EXISTS idx_inv_ledger_pit ON inventory_ledger (item_id, batch_id, created_at);

-- =========================================================================
-- MIGRATION BACKFILL LOGIC
-- =========================================================================

-- Step A: Backfill item.weighted_average_cost based on current active batches
UPDATE item i
SET weighted_average_cost = (
    SELECT COALESCE(SUM(ib.quantity * ib.purchase_rate) / NULLIF(SUM(ib.quantity), 0), i.purchase_rate)
    FROM item_batch ib
    WHERE ib.item_id = i.id AND ib.quantity > 0
);

-- Fallback for items with 0 stock: use their static purchase_rate
UPDATE item SET weighted_average_cost = purchase_rate WHERE weighted_average_cost = 0 OR weighted_average_cost IS NULL;

-- Step B: Backfill inventory_ledger unit_cost based on the associated item_batch purchase_rate
UPDATE inventory_ledger il
SET unit_cost = ib.purchase_rate,
    total_value = ABS(il.quantity_change) * ib.purchase_rate
FROM item_batch ib
WHERE il.batch_id = ib.id AND il.unit_cost = 0;

-- Step C: For any orphaned ledger entries without a batch, fallback to item WAC
UPDATE inventory_ledger il
SET unit_cost = i.weighted_average_cost,
    total_value = ABS(il.quantity_change) * i.weighted_average_cost
FROM item i
WHERE il.item_id = i.id AND il.unit_cost = 0;
