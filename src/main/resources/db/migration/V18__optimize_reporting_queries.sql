-- Optimization for GSTR-2B Reconciliation and Purchase Reports
-- Functional indexes for normalized invoice number matching
CREATE INDEX IF NOT EXISTS idx_purchase_inv_normalized_key ON purchase_invoice (
    tenant_id, 
    COALESCE(NULLIF(REGEXP_REPLACE(REGEXP_REPLACE(UPPER(TRIM(COALESCE(vendor_invoice_no, invoice_no))), '[^A-Z0-9]', '', 'g'), '^0+', ''), ''), 'NO_VENDOR_INV')
);

CREATE INDEX IF NOT EXISTS idx_portal_doc_normalized_key ON gst_portal_purchase_doc (
    tenant_id,
    COALESCE(NULLIF(REGEXP_REPLACE(REGEXP_REPLACE(UPPER(TRIM(document_number)), '[^A-Z0-9]', '', 'g'), '^0+', ''), ''), 'NO_SUPPLIER_INV')
);

-- Optimization for Advance Order Fulfillment Reports
CREATE INDEX IF NOT EXISTS idx_advance_order_fulfillment_lookup ON advance_order_item (tenant_id, advance_order_id, item_id);

-- Speed up Clinical Dashboard date-range queries
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_date_covering ON purchase_invoice (tenant_id, invoice_date DESC, id);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_date_covering ON sales_invoice (tenant_id, invoice_date DESC, id);
