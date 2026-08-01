-- V63: Phase 2 Architecture Hardening & Financial Reconciliation

-- 1. Item Archival Audit
ALTER TABLE item ADD COLUMN IF NOT EXISTS archived_at TIMESTAMP;
ALTER TABLE item ADD COLUMN IF NOT EXISTS archived_by INTEGER;
ALTER TABLE item ADD COLUMN IF NOT EXISTS archive_reason VARCHAR(255);

-- 2. Pharmacy Pack Size & Pricing Semantics
ALTER TABLE item ADD COLUMN IF NOT EXISTS pack_size NUMERIC(12,4);
ALTER TABLE item ADD COLUMN IF NOT EXISTS purchase_pack_price NUMERIC(12,2);
ALTER TABLE item ADD COLUMN IF NOT EXISTS sale_pack_price NUMERIC(12,2);
ALTER TABLE item ADD COLUMN IF NOT EXISTS unit_purchase_price NUMERIC(12,4);
ALTER TABLE item ADD COLUMN IF NOT EXISTS unit_sale_price NUMERIC(12,4);

ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS pack_size NUMERIC(12,4);
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS purchase_pack_price NUMERIC(12,2);
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS unit_purchase_price NUMERIC(12,4);
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS net_quantity_units NUMERIC(12,4);

ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS pack_size NUMERIC(12,4);
ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS sale_pack_price NUMERIC(12,2);
ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS unit_sale_price NUMERIC(12,4);
ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS net_quantity_units NUMERIC(12,4);

-- 3. Day Closure Payment Reconciliation Buckets
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS system_bank_transfer NUMERIC(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS system_credit NUMERIC(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS system_other NUMERIC(12,2) DEFAULT 0;

-- 4. Canonical GST ITC Ledger Table
CREATE TABLE IF NOT EXISTS gst_itc_ledger (
    id BIGSERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    purchase_invoice_id INTEGER NOT NULL,
    purchase_item_id INTEGER NULL,
    tax_period VARCHAR(7) NOT NULL,
    itc_eligibility VARCHAR(30) NOT NULL DEFAULT 'ELIGIBLE',
    taxable_value NUMERIC(12,2) DEFAULT 0,
    cgst_amount NUMERIC(12,2) DEFAULT 0,
    sgst_amount NUMERIC(12,2) DEFAULT 0,
    igst_amount NUMERIC(12,2) DEFAULT 0,
    cess_amount NUMERIC(12,2) DEFAULT 0,
    tax_amount NUMERIC(12,2) DEFAULT 0,
    source_type VARCHAR(30) DEFAULT 'BOOKS',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_gst_itc_ledger_tenant_period ON gst_itc_ledger (tenant_id, tax_period);
CREATE INDEX IF NOT EXISTS idx_gst_itc_ledger_purchase_inv ON gst_itc_ledger (tenant_id, purchase_invoice_id);

-- 5. Backfill Data Strategy with Tenant-Context Awareness
DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM item LOOP
        PERFORM set_config('app.tenant_id', t_id::text, true);
        UPDATE item
        SET pack_size = COALESCE(NULLIF(ratio, 0), 1.0),
            unit_purchase_price = CASE
                WHEN COALESCE(purchase_rate, 0) > 0 AND COALESCE(NULLIF(ratio, 0), 1) > 0
                THEN purchase_rate / NULLIF(ratio, 0)
                ELSE purchase_rate
            END,
            unit_sale_price = CASE
                WHEN COALESCE(selling_rate, 0) > 0 AND COALESCE(NULLIF(ratio, 0), 1) > 0
                THEN selling_rate / NULLIF(ratio, 0)
                ELSE selling_rate
            END,
            purchase_pack_price = purchase_rate,
            sale_pack_price = selling_rate
        WHERE tenant_id = t_id AND pack_size IS NULL;
    END LOOP;
END $$;

DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM purchase_item LOOP
        PERFORM set_config('app.tenant_id', t_id::text, true);
        UPDATE purchase_item pi
        SET pack_size = COALESCE(i.pack_size, 1.0),
            purchase_pack_price = COALESCE(pi.purchase_rate, 0),
            unit_purchase_price = CASE
                WHEN COALESCE(pi.purchase_rate, 0) > 0 AND COALESCE(i.pack_size, 1) > 0
                THEN pi.purchase_rate / i.pack_size
                ELSE COALESCE(pi.purchase_rate, 0)
            END,
            net_quantity_units = COALESCE(pi.quantity, 0) * COALESCE(i.pack_size, 1.0) + COALESCE(pi.loose_quantity, 0)
        FROM item i
        WHERE pi.item_id = i.id AND pi.tenant_id = i.tenant_id AND pi.tenant_id = t_id AND pi.pack_size IS NULL;
    END LOOP;
END $$;

DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM sales_item LOOP
        PERFORM set_config('app.tenant_id', t_id::text, true);
        UPDATE sales_item si
        SET pack_size = COALESCE(i.pack_size, 1.0),
            sale_pack_price = COALESCE(si.mrp, 0),
            unit_sale_price = CASE
                WHEN COALESCE(si.mrp, 0) > 0 AND COALESCE(i.pack_size, 1) > 0
                THEN si.mrp / i.pack_size
                ELSE COALESCE(si.mrp, 0)
            END,
            net_quantity_units = COALESCE(si.quantity, 0) * COALESCE(i.pack_size, 1.0) + COALESCE(si.loose_quantity, 0)
        FROM item i
        WHERE si.item_id = i.id AND si.tenant_id = i.tenant_id AND si.tenant_id = t_id AND si.pack_size IS NULL;
    END LOOP;
END $$;
