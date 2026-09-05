-- =============================================================================
-- V53: Tenant RLS and Flyway-Owned Catalog/Index Governance
--
-- Removes the need for Java startup/DAO runtime DDL by creating the global
-- medicine/HSN catalog tables and critical indexes through Flyway. Also enables
-- fail-closed tenant RLS for every public base table that has a tenant_id column.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE SCHEMA IF NOT EXISTS appsec;

CREATE OR REPLACE FUNCTION appsec.current_tenant_id()
RETURNS INTEGER
LANGUAGE sql
STABLE
AS $$
    SELECT NULLIF(current_setting('app.tenant_id', true), '')::INTEGER
$$;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'arogyapos_rls_maintenance') THEN
        CREATE ROLE arogyapos_rls_maintenance NOLOGIN;
    END IF;
EXCEPTION
    WHEN insufficient_privilege THEN
        RAISE NOTICE 'Skipping arogyapos_rls_maintenance role creation; create/grant it in DBA bootstrap for maintenance refreshes.';
END $$;

CREATE OR REPLACE FUNCTION appsec.rls_maintenance_allowed()
RETURNS BOOLEAN
LANGUAGE plpgsql
STABLE
AS $$
BEGIN
    RETURN current_setting('app.rls_maintenance', true) = 'true'
       AND EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'arogyapos_rls_maintenance')
       AND pg_has_role(current_user, 'arogyapos_rls_maintenance', 'member');
END $$;

CREATE TABLE IF NOT EXISTS hsn_master (
    id          SERIAL PRIMARY KEY,
    hsn_code    VARCHAR(50) UNIQUE NOT NULL,
    description TEXT,
    cgst        NUMERIC(5,2),
    sgst        NUMERIC(5,2),
    igst        NUMERIC(5,2)
);

ALTER TABLE hsn_master ALTER COLUMN hsn_code TYPE VARCHAR(50);

CREATE TABLE IF NOT EXISTS medicine_master (
    id                SERIAL PRIMARY KEY,
    brand_name        VARCHAR(255) UNIQUE NOT NULL,
    generic_name      VARCHAR(500),
    hsn_code          VARCHAR(50),
    category_name     VARCHAR(100),
    manufacturer_name VARCHAR(255),
    drug_schedule     VARCHAR(50),
    pack_size_label   VARCHAR(100),
    unit_name         VARCHAR(50),
    unit_symbol       VARCHAR(10),
    mrp               NUMERIC(10,2),
    ratio             NUMERIC(10,2),
    net_content       VARCHAR(100)
);

ALTER TABLE medicine_master ADD COLUMN IF NOT EXISTS pack_size_label VARCHAR(100);
ALTER TABLE medicine_master ADD COLUMN IF NOT EXISTS unit_name VARCHAR(50);
ALTER TABLE medicine_master ADD COLUMN IF NOT EXISTS unit_symbol VARCHAR(10);
ALTER TABLE medicine_master ADD COLUMN IF NOT EXISTS mrp NUMERIC(10,2);
ALTER TABLE medicine_master ADD COLUMN IF NOT EXISTS ratio NUMERIC(10,2);
ALTER TABLE medicine_master ADD COLUMN IF NOT EXISTS net_content VARCHAR(100);

CREATE TABLE IF NOT EXISTS gl_account_template (
    code         VARCHAR(30) PRIMARY KEY,
    name         VARCHAR(200) NOT NULL,
    account_type VARCHAR(20) NOT NULL
);

INSERT INTO gl_account_template (code, name, account_type) VALUES
    ('CASH', 'Cash in Hand', 'ASSET'),
    ('BANK', 'Bank / UPI / Digital Clearing', 'ASSET'),
    ('AR_TRADE', 'Sundry Debtors - Trade', 'ASSET'),
    ('AP_TRADE', 'Sundry Creditors - Trade', 'LIABILITY'),
    ('SALES_DOM', 'Sales - Domestic', 'INCOME'),
    ('PURCHASES', 'Purchases / Inventory Inward', 'EXPENSE'),
    ('GST_OUT_CGST', 'GST Output - CGST', 'LIABILITY'),
    ('GST_OUT_SGST', 'GST Output - SGST', 'LIABILITY'),
    ('GST_OUT_IGST', 'GST Output - IGST', 'LIABILITY'),
    ('GST_OUT_CESS', 'GST Output - Cess', 'LIABILITY'),
    ('GST_IN_CGST', 'GST Input - CGST (ITC)', 'ASSET'),
    ('GST_IN_SGST', 'GST Input - SGST (ITC)', 'ASSET'),
    ('GST_IN_IGST', 'GST Input - IGST (ITC)', 'ASSET'),
    ('GST_IN_CESS', 'GST Input - Cess (ITC)', 'ASSET'),
    ('GST_PAYABLE_CGST', 'GST Payable - CGST', 'LIABILITY'),
    ('GST_PAYABLE_SGST', 'GST Payable - SGST', 'LIABILITY'),
    ('GST_PAYABLE_IGST', 'GST Payable - IGST', 'LIABILITY'),
    ('GST_PAYABLE_CESS', 'GST Payable - Cess', 'LIABILITY'),
    ('RCM_OUT_CGST', 'RCM Output Tax Payable - CGST', 'LIABILITY'),
    ('RCM_OUT_SGST', 'RCM Output Tax Payable - SGST', 'LIABILITY'),
    ('RCM_OUT_IGST', 'RCM Output Tax Payable - IGST', 'LIABILITY'),
    ('RCM_ITC_CGST', 'RCM Input Tax Credit - CGST', 'ASSET'),
    ('RCM_ITC_SGST', 'RCM Input Tax Credit - SGST', 'ASSET'),
    ('RCM_ITC_IGST', 'RCM Input Tax Credit - IGST', 'ASSET'),
    ('ROUND_OFF', 'Round Off', 'INCOME'),
    ('OTHER_PURCHASE_CHARGES', 'Other Purchase Charges', 'EXPENSE')
ON CONFLICT (code) DO UPDATE
SET name = EXCLUDED.name,
    account_type = EXCLUDED.account_type;

CREATE INDEX IF NOT EXISTS idx_hsn_master_hsn_trgm
    ON hsn_master USING gin (hsn_code gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_hsn_master_desc_trgm
    ON hsn_master USING gin (description gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_medicine_master_brand_btree
    ON medicine_master (brand_name);

CREATE INDEX IF NOT EXISTS idx_medicine_master_generic_btree
    ON medicine_master (generic_name);

CREATE INDEX IF NOT EXISTS idx_medicine_master_cat_btree
    ON medicine_master (category_name);

CREATE INDEX IF NOT EXISTS idx_medicine_master_mfr_btree
    ON medicine_master (manufacturer_name);

CREATE INDEX IF NOT EXISTS idx_medicine_master_brand_trgm
    ON medicine_master USING gin (brand_name gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_medicine_master_generic_trgm
    ON medicine_master USING gin (generic_name gin_trgm_ops);

CREATE INDEX IF NOT EXISTS idx_medicine_master_lower_brand
    ON medicine_master (lower(brand_name));

CREATE INDEX IF NOT EXISTS idx_category_tenant_name
    ON category (tenant_id, name);

CREATE INDEX IF NOT EXISTS idx_sales_item_sales_id
    ON sales_item (sales_id);

CREATE INDEX IF NOT EXISTS idx_sales_item_item_id
    ON sales_item (item_id);

CREATE INDEX IF NOT EXISTS idx_purchase_item_purchase_id
    ON purchase_item (purchase_id);

CREATE INDEX IF NOT EXISTS idx_purchase_item_item_id
    ON purchase_item (item_id);

CREATE INDEX IF NOT EXISTS idx_held_sale_held_at
    ON held_sale (held_at);

CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_date_status
    ON sales_invoice (tenant_id, invoice_date DESC, status);

CREATE INDEX IF NOT EXISTS idx_sales_return_tenant_date
    ON sales_return (tenant_id, return_date DESC);

CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_date
    ON purchase_invoice (tenant_id, invoice_date DESC);

CREATE INDEX IF NOT EXISTS idx_purchase_return_tenant_date
    ON purchase_return (tenant_id, return_date DESC);

CREATE INDEX IF NOT EXISTS idx_item_tenant_active
    ON item (tenant_id, is_active, current_stock, reorder_level);

CREATE INDEX IF NOT EXISTS idx_customer_tenant_name
    ON customer (tenant_id, name);

CREATE INDEX IF NOT EXISTS idx_sales_return_sales_id
    ON sales_return (sales_id);

CREATE INDEX IF NOT EXISTS idx_sales_invoice_customer_id
    ON sales_invoice (customer_id);

CREATE INDEX IF NOT EXISTS idx_sales_return_date_id
    ON sales_return (return_date DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_sales_item_sales_id_tenant
    ON sales_item (sales_id, tenant_id);

CREATE INDEX IF NOT EXISTS idx_purchase_item_purchase_id_tenant
    ON purchase_item (purchase_id, tenant_id);

CREATE INDEX IF NOT EXISTS idx_item_batch_item_qty_expiry
    ON item_batch (item_id, tenant_id, quantity, expiry_date);

CREATE INDEX IF NOT EXISTS idx_gst_upload_log_period_tenant
    ON gst_upload_log (tenant_id, period);

CREATE INDEX IF NOT EXISTS idx_item_name_lower
    ON item (tenant_id, lower(name));

CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_month_active
    ON sales_invoice (tenant_id, invoice_date, net_amount)
    WHERE status IS DISTINCT FROM 'Cancelled';

CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_month
    ON purchase_invoice (tenant_id, invoice_date, net_amount);

CREATE INDEX IF NOT EXISTS idx_sales_item_tenant_item_id
    ON sales_item (tenant_id, item_id, sales_id);

DO $$
DECLARE
    tenant_table RECORD;
BEGIN
    FOR tenant_table IN
        SELECT c.table_schema, c.table_name
        FROM information_schema.columns c
        JOIN information_schema.tables t
          ON t.table_schema = c.table_schema
         AND t.table_name = c.table_name
        WHERE c.table_schema = 'public'
          AND c.column_name = 'tenant_id'
          AND t.table_type = 'BASE TABLE'
    LOOP
        EXECUTE format('ALTER TABLE %I.%I ENABLE ROW LEVEL SECURITY',
                       tenant_table.table_schema, tenant_table.table_name);
        EXECUTE format('ALTER TABLE %I.%I FORCE ROW LEVEL SECURITY',
                       tenant_table.table_schema, tenant_table.table_name);
        EXECUTE format('DROP POLICY IF EXISTS tenant_isolation ON %I.%I',
                       tenant_table.table_schema, tenant_table.table_name);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I.%I USING (tenant_id = appsec.current_tenant_id() OR appsec.rls_maintenance_allowed()) WITH CHECK (tenant_id = appsec.current_tenant_id() OR appsec.rls_maintenance_allowed())',
            tenant_table.table_schema,
            tenant_table.table_name
        );
    END LOOP;
END $$;
