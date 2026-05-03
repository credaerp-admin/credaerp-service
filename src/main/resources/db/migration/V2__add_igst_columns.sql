-- ====================================================================
-- SCHEMA MIGRATION: P0-002 - Add IGST Storage to Database
-- Database: PostgreSQL (ArogyaPOS)
-- Created: April 25, 2026
-- Status: IDEMPOTENT - Safe to run multiple times
-- ====================================================================

-- ===== SALES_ITEM TABLE =====
ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(10,2) DEFAULT 0;
ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS is_interstate BOOLEAN DEFAULT FALSE;

-- ===== SALES_INVOICE TABLE =====
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(12,2) DEFAULT 0;

-- ===== PURCHASE_ITEM TABLE =====
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(10,2) DEFAULT 0;
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS is_interstate BOOLEAN DEFAULT FALSE;

-- ===== PURCHASE_INVOICE TABLE =====
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(12,2) DEFAULT 0;

-- ===== SALES_RETURN_ITEM TABLE =====
ALTER TABLE sales_return_item ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(10,2) DEFAULT 0;

-- ===== SALES_RETURN TABLE =====
ALTER TABLE sales_return ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(12,2) DEFAULT 0;

-- ===== PURCHASE_RETURN_ITEM TABLE =====
ALTER TABLE purchase_return_item ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(10,2) DEFAULT 0;

-- ===== PURCHASE_RETURN TABLE =====
ALTER TABLE purchase_return ADD COLUMN IF NOT EXISTS igst_amount DECIMAL(12,2) DEFAULT 0;

-- ===== ADD CONSTRAINTS =====
-- Ensure tax components sum to total tax (within 0.01 paise tolerance for rounding)
DO $$ 
BEGIN 
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'check_sales_item_tax_components') THEN
        ALTER TABLE sales_item ADD CONSTRAINT check_sales_item_tax_components
            CHECK (ABS(cgst_amount + sgst_amount + igst_amount - tax_amount) < 0.01);
    END IF;

    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'check_purchase_item_tax_components') THEN
        ALTER TABLE purchase_item ADD CONSTRAINT check_purchase_item_tax_components
            CHECK (ABS(cgst_amount + sgst_amount + igst_amount - tax_amount) < 0.01);
    END IF;
END $$;

-- ===== CREATE PERFORMANCE INDEXES =====
CREATE INDEX IF NOT EXISTS idx_sales_item_interstate
    ON sales_item(is_interstate, tenant_id);

CREATE INDEX IF NOT EXISTS idx_sales_item_igst
    ON sales_item(igst_amount) WHERE igst_amount > 0;

CREATE INDEX IF NOT EXISTS idx_purchase_item_interstate
    ON purchase_item(is_interstate, tenant_id);

CREATE INDEX IF NOT EXISTS idx_purchase_item_igst
    ON purchase_item(igst_amount) WHERE igst_amount > 0;

-- ===== VERIFICATION QUERY =====
-- Run after migration to verify constraint works:
-- SELECT COUNT(*) FROM sales_item WHERE ABS(cgst_amount + sgst_amount + igst_amount - tax_amount) >= 0.01;
-- Expected: 0 rows (all data valid)

-- ====================================================================
-- END OF MIGRATION P0-002
-- ====================================================================

