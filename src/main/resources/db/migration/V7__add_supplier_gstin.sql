-- P0_007_add_supplier_gstin.sql
-- Adding supplier_gstin to purchase_invoice for GSTR-2B reconciliation
-- and backfilling data from vendor table.

-- 1. Add Column
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS supplier_gstin VARCHAR(15);

-- 2. Backfill historical records from vendor table
-- This assumes vendor_id is a foreign key to vendor(id)
UPDATE purchase_invoice pi
SET supplier_gstin = v.gst_no
FROM vendor v
WHERE pi.vendor_id = v.id
AND pi.supplier_gstin IS NULL;

-- 3. Add Index for performance in reconciliation queries
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_supplier_gstin ON purchase_invoice(supplier_gstin);
