-- Add retail-specific columns to item table for multi-vertical support
-- This ensures compatibility with the latest ItemDAO changes
ALTER TABLE item ADD COLUMN IF NOT EXISTS style_code VARCHAR(100);
ALTER TABLE item ADD COLUMN IF NOT EXISTS material VARCHAR(100);
ALTER TABLE item ADD COLUMN IF NOT EXISTS gender VARCHAR(50);
