-- ArogyaPOS Performance Optimization Script
-- Execute this once against your production database

CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_date ON sales_invoice (tenant_id, invoice_date);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_date ON purchase_invoice (tenant_id, invoice_date);
CREATE INDEX IF NOT EXISTS idx_sales_return_tenant_date ON sales_return (tenant_id, return_date);
CREATE INDEX IF NOT EXISTS idx_sales_return_tenant_sales ON sales_return (tenant_id, sales_id);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_invoice_no_trgm ON sales_invoice USING gin (lower(invoice_no) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_invoice_no_trgm ON purchase_invoice USING gin (lower(invoice_no) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_sales_return_return_no_trgm ON sales_return USING gin (lower(return_no) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS idx_item_batch_tenant_expiry ON item_batch (tenant_id, expiry_date);
CREATE INDEX IF NOT EXISTS idx_item_batch_positive_tenant_item_expiry ON item_batch (tenant_id, item_id, expiry_date)
    WHERE quantity > 0;
CREATE INDEX IF NOT EXISTS idx_sales_item_tenant_sales ON sales_item (tenant_id, sales_id);
CREATE INDEX IF NOT EXISTS idx_sales_item_tenant_item ON sales_item (tenant_id, item_id);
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
CREATE INDEX IF NOT EXISTS idx_sales_invoice_pending_customer ON sales_invoice (tenant_id, customer_id, invoice_date)
    WHERE balance_amount > 0 AND status <> 'Cancelled';
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_pending_vendor ON purchase_invoice (tenant_id, vendor_id, invoice_date)
    WHERE balance_amount > 0;
CREATE INDEX IF NOT EXISTS idx_purchase_return_tenant_purchase ON purchase_return (tenant_id, purchase_id);
CREATE INDEX IF NOT EXISTS idx_purchase_return_tenant_date ON purchase_return (tenant_id, return_date DESC);
CREATE INDEX IF NOT EXISTS idx_purchase_return_return_no_trgm ON purchase_return USING gin (lower(return_no) gin_trgm_ops);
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
