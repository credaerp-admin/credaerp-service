-- =================================================================================
-- V39: Performance Hardening & Indexing
-- =================================================================================
-- This migration injects critical composite and covering indexes designed to make
-- massive aggregation queries (GSTR3B, Dashboard, Analytics) SARGable and fast.
-- It focuses on preventing full table scans over multi-million row datasets.

-- 1. Analytics Aggregation Covering Index
CREATE INDEX IF NOT EXISTS idx_sales_item_analytics 
ON sales_item (tenant_id, sales_id, item_id) INCLUDE (quantity, loose_quantity, variant_id);

-- 2. GST & Financial Reports Covering Index (Sales)
CREATE INDEX IF NOT EXISTS idx_sales_item_gst 
ON sales_item (tenant_id, sales_id) INCLUDE (taxable_value, tax_amount, cgst_amount, sgst_amount, igst_amount, gst_supply_category);

-- 3. GST & Financial Reports Covering Index (Purchases)
CREATE INDEX IF NOT EXISTS idx_pur_item_gst 
ON purchase_item (tenant_id, purchase_id) INCLUDE (net_amount, tax_amount, cgst_amount, sgst_amount, igst_amount);

-- 4. Inventory Ledger Point-in-Time (PITR) Recovery Index
-- Drops suboptimal batch index if not heavily used, and provides exact item valuation lookups
CREATE INDEX IF NOT EXISTS idx_inv_ledger_tenant_item_date 
ON inventory_ledger (tenant_id, item_id, created_at DESC) INCLUDE (quantity_change, unit_cost, total_value);

-- 5. Dashboard Monthly Trend Optimization
CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_month 
ON sales_invoice (tenant_id, invoice_date DESC, status) INCLUDE (net_amount);
