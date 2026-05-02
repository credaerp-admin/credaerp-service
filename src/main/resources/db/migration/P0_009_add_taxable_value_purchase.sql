-- Migration: Add taxable_value to purchase_item
-- Version: P0_009

-- 1. Add taxable_value column to purchase_item table
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS taxable_value DECIMAL(10,2) DEFAULT 0;

-- 2. Populate historical data: net_amount - tax_amount
UPDATE purchase_item 
SET taxable_value = net_amount - tax_amount 
WHERE taxable_value = 0 AND net_amount > 0;

-- 3. Update DatabaseInitializer.java references (if any exist, handled in Java)
