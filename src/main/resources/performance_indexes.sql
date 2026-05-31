-- ArogyaPOS Performance Optimization Script
-- Execute this once against your production database

-- Core Dashboard Queries Optimization
CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_date ON sales_invoice (tenant_id, invoice_date DESC);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_date ON purchase_invoice (tenant_id, invoice_date DESC);
CREATE INDEX IF NOT EXISTS idx_sales_return_tenant_date ON sales_return (tenant_id, return_date DESC);
CREATE INDEX IF NOT EXISTS idx_sales_return_tenant_sales ON sales_return (tenant_id, sales_id);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_status_date ON sales_invoice (tenant_id, status, invoice_date DESC);
CREATE INDEX IF NOT EXISTS idx_purchase_return_tenant_date ON purchase_return (tenant_id, return_date DESC);
CREATE INDEX IF NOT EXISTS idx_purchase_return_financial ON purchase_return (tenant_id, financial_impact_applied, return_date DESC);

-- DASHBOARD OPTIMIZATION: Sales & Returns composite indexes
CREATE INDEX IF NOT EXISTS idx_sales_invoice_dashboard_v2 ON sales_invoice (tenant_id, invoice_date, status) INCLUDE (net_amount);
CREATE INDEX IF NOT EXISTS idx_sales_return_dashboard_v2 ON sales_return (tenant_id, return_date) INCLUDE (net_amount);

-- CRITICAL: Top Selling Items Query Optimization
-- This query was taking 821ms, optimize with composite index
CREATE INDEX IF NOT EXISTS idx_sales_item_tenant_sales_qty ON sales_item (tenant_id, sales_id, item_id, quantity);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_date_status ON sales_invoice (tenant_id, invoice_date DESC, status);

-- CRITICAL: Backup History Query Optimization
-- Simple MAX query was taking 550ms - needs index on status and date
CREATE INDEX IF NOT EXISTS idx_backup_history_status_created ON backup_history (status, created_at DESC);

-- Search Indexes
CREATE INDEX IF NOT EXISTS idx_sales_invoice_invoice_no_trgm ON sales_invoice USING gin (lower(invoice_no) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_invoice_no_trgm ON purchase_invoice USING gin (lower(invoice_no) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_sales_return_return_no_trgm ON sales_return USING gin (lower(return_no) gin_trgm_ops);

-- Batch & Expiry Queries
CREATE INDEX IF NOT EXISTS idx_item_batch_tenant_expiry ON item_batch (tenant_id, expiry_date DESC);
CREATE INDEX IF NOT EXISTS idx_item_batch_positive_tenant_item_expiry ON item_batch (tenant_id, item_id, expiry_date)
    WHERE quantity > 0;

-- Sales Item & Purchases Relationships
CREATE INDEX IF NOT EXISTS idx_sales_item_tenant_sales ON sales_item (tenant_id, sales_id);
CREATE INDEX IF NOT EXISTS idx_sales_item_tenant_item ON sales_item (tenant_id, item_id);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_payment_sales ON sales_invoice_payment (sales_invoice_id, tenant_id);

-- Item Queries
CREATE INDEX IF NOT EXISTS idx_item_tenant_active ON item (tenant_id, is_active);
CREATE INDEX IF NOT EXISTS idx_item_intelligence_cold_order
    ON item (
        tenant_id,
        (CASE
            WHEN COALESCE(current_stock, 0) <= 0 THEN 0
            WHEN COALESCE(current_stock, 0) <= COALESCE(reorder_level, 0)
                AND COALESCE(reorder_level, 0) > 0 THEN 2
            ELSE 4
        END),
        name
    )
    INCLUDE (id, current_stock, reorder_level)
    WHERE is_active = true;

-- Outstanding Receivables/Payables
CREATE INDEX IF NOT EXISTS idx_sales_invoice_pending_customer ON sales_invoice (tenant_id, customer_id, invoice_date DESC)
    WHERE balance_amount > 0 AND status <> 'Cancelled';
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_pending_vendor ON purchase_invoice (tenant_id, vendor_id, invoice_date DESC)
    WHERE balance_amount > 0;

-- Procurement Optimization
CREATE INDEX IF NOT EXISTS idx_purchase_return_tenant_purchase ON purchase_return (tenant_id, purchase_id);
CREATE INDEX IF NOT EXISTS idx_shortage_procurement_tenant_status_ordered
    ON shortage (tenant_id, status, COALESCE(ordered_at, created_at) DESC, id DESC);

-- Advanced Search Optimization (Items)
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE INDEX IF NOT EXISTS idx_item_name_trgm ON item USING gin (name gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_item_generic_trgm ON item USING gin (generic_name gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_item_barcode_trgm ON item USING gin (barcode gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_item_batch_batch_no_trgm ON item_batch USING gin (batch_no gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_item_barcode_tenant ON item (barcode, tenant_id);
CREATE INDEX IF NOT EXISTS idx_item_barcode_prefix_tenant ON item (tenant_id, lower(barcode) text_pattern_ops) WHERE barcode IS NOT NULL AND barcode <> '' AND is_active = true;
CREATE INDEX IF NOT EXISTS idx_brand_name_trgm ON brand USING gin (name gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_manufacturer_name_trgm ON manufacturer USING gin (name gin_trgm_ops);

-- Advanced Search Optimization (Customers)
CREATE INDEX IF NOT EXISTS idx_customer_name_trgm ON customer USING gin (name gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_customer_phone_trgm ON customer USING gin (phone gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_customer_email_trgm ON customer USING gin (email gin_trgm_ops);

-- Advanced Search Optimization (Vendors)
CREATE INDEX IF NOT EXISTS idx_vendor_name_trgm ON vendor USING gin (name gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_vendor_contact_person_trgm ON vendor USING gin (contact_person gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_vendor_phone_trgm ON vendor USING gin (phone gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_vendor_email_trgm ON vendor USING gin (email gin_trgm_ops);

-- Held Sales Optimization
CREATE INDEX IF NOT EXISTS idx_held_sale_tenant ON held_sale (tenant_id);
CREATE INDEX IF NOT EXISTS idx_held_sale_cleanup ON held_sale (tenant_id, held_at DESC);

-- Category Browsing Optimization
CREATE INDEX IF NOT EXISTS idx_category_tenant_name ON category (tenant_id, name);

-- Analytics Optimization
CREATE INDEX IF NOT EXISTS idx_sales_item_quantity ON sales_item (sales_id, item_id, quantity);
CREATE INDEX IF NOT EXISTS idx_customer_tenant ON customer (tenant_id);
CREATE INDEX IF NOT EXISTS idx_vendor_tenant_active ON vendor (tenant_id, is_active);

-- RUN ANALYZE ON CORE TABLES
-- ANALYZE item;
-- ANALYZE item_batch;
-- ANALYZE sales_invoice;
-- ANALYZE sales_item;
-- ANALYZE held_sale;

-- =================================================================================
-- V39: Performance Hardening & Indexing (Aggregations & Reports)
-- =================================================================================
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
CREATE INDEX IF NOT EXISTS idx_inv_ledger_tenant_item_date 
ON inventory_ledger (tenant_id, item_id, created_at DESC) INCLUDE (quantity_change, unit_cost, total_value);

-- 5. Dashboard Monthly Trend Optimization
CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_month 
ON sales_invoice (tenant_id, invoice_date DESC, status) INCLUDE (net_amount);
