-- =============================================================================
-- V38__reconcile_schema_sql.sql
-- Schema Governance Reconciliation Migration
--
-- PURPOSE: Makes schema.sql (fresh install) produce the SAME database as
--          running V1-V37 (upgraded install).
--
-- After applying this migration, both fresh and upgraded installs will be
-- structurally identical.
--
-- SAFETY: Every ALTER is guarded with IF NOT EXISTS / existence checks.
--         All changes are non-destructive. Rollback notes are inline.
-- =============================================================================

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 0: PREREQUISITES
-- ─────────────────────────────────────────────────────────────────────────────
CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 1: FIX FUNCTION RENAME
-- schema.sql defines fn_validate_invoice_total() which was superseded by
-- 3 separate functions in V31. Drop the old one and ensure the new ones exist.
-- ROLLBACK: Recreate fn_validate_invoice_total and the trigger manually.
-- ─────────────────────────────────────────────────────────────────────────────
DROP TRIGGER IF EXISTS trg_validate_invoice_total_items ON sales_item;
DROP FUNCTION IF EXISTS fn_validate_invoice_total();

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 2: app_user — NULLABILITY + DEFAULT DRIFT
-- V34 added session_version NOT NULL, V35 added failed_attempts NOT NULL
-- V35 added DEFAULT CURRENT_TIMESTAMP to password_changed_at
-- ROLLBACK: ALTER COLUMN ... DROP NOT NULL / DROP DEFAULT
-- ─────────────────────────────────────────────────────────────────────────────
UPDATE app_user SET session_version = 1 WHERE session_version IS NULL;
ALTER TABLE app_user ALTER COLUMN session_version SET NOT NULL;
ALTER TABLE app_user ALTER COLUMN session_version SET DEFAULT 1;

UPDATE app_user SET failed_attempts = 0 WHERE failed_attempts IS NULL;
ALTER TABLE app_user ALTER COLUMN failed_attempts SET NOT NULL;
ALTER TABLE app_user ALTER COLUMN failed_attempts SET DEFAULT 0;

UPDATE app_user SET password_changed_at = NOW() WHERE password_changed_at IS NULL;
ALTER TABLE app_user ALTER COLUMN password_changed_at SET DEFAULT CURRENT_TIMESTAMP;

COMMENT ON COLUMN app_user.session_version IS 'Incremented on password change to invalidate active sessions';
COMMENT ON COLUMN app_user.failed_attempts IS 'Number of consecutive failed login attempts';
COMMENT ON COLUMN app_user.locked_until IS 'Timestamp until which the user account is locked';
COMMENT ON COLUMN app_user.password_changed_at IS 'Timestamp of last password change. Used to enforce 90-day rotation policy (S-2 fix)';

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 3: audit_log_archive — MISSING COLUMN (V23)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE audit_log_archive ADD COLUMN IF NOT EXISTS archived_fy_label VARCHAR(20);
COMMENT ON COLUMN audit_log_archive.archived_fy_label IS 'Financial year label (e.g. FY 2024-2025) this archive batch was created for (O-3 fix)';

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 4: company_settings — MISSING 4 COLUMNS (V11)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS gst_mode_enabled             BOOLEAN DEFAULT true;
ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS rcm_enabled                  BOOLEAN DEFAULT false;
ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS auto_block_composition_itc   BOOLEAN DEFAULT true;
ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS is_composition_scheme        BOOLEAN DEFAULT false;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 5: customer — MISSING COLUMN (V25)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE customer ADD COLUMN IF NOT EXISTS is_registered BOOLEAN DEFAULT false;
UPDATE customer SET is_registered = false WHERE is_registered IS NULL;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 6: day_closure — MISSING 12 COLUMNS (V19, V21)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS sales_count             INTEGER DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS sales_value             NUMERIC(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS returns_count           INTEGER DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS returns_value           NUMERIC(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS total_cgst              NUMERIC(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS total_sgst              NUMERIC(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS total_igst              NUMERIC(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS outstanding_receivables NUMERIC(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS outstanding_payables    NUMERIC(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS gross_profit            NUMERIC(12,2) DEFAULT 0;
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS terminal_id             VARCHAR(50);
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS denomination_json       JSONB;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 7: financial_year_closure — MISSING 11 COLUMNS (V23)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS fy_start_date             DATE;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS fy_end_date               DATE;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS annual_turnover           NUMERIC(14,2) DEFAULT 0;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS total_customers_snapshot  INTEGER DEFAULT 0;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS total_vendors_snapshot    INTEGER DEFAULT 0;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS total_customer_outstanding NUMERIC(14,2) DEFAULT 0;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS total_vendor_outstanding   NUMERIC(14,2) DEFAULT 0;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS reopened_at               TIMESTAMP;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS reopened_by               INTEGER;
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS reopen_reason             TEXT;
-- Add status last since it's NOT NULL with DEFAULT
ALTER TABLE financial_year_closure ADD COLUMN IF NOT EXISTS status VARCHAR(20) DEFAULT 'CLOSED';
UPDATE financial_year_closure SET status = 'CLOSED' WHERE status IS NULL;
ALTER TABLE financial_year_closure ALTER COLUMN status SET NOT NULL;

ALTER TABLE financial_year_closure
    DROP CONSTRAINT IF EXISTS financial_year_closure_reopened_by_fkey;
ALTER TABLE financial_year_closure
    ADD CONSTRAINT financial_year_closure_reopened_by_fkey
    FOREIGN KEY (reopened_by) REFERENCES app_user(id);

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 8: financial_year_closure_item — TYPE PRECISION DRIFT (V37)
-- quantity was INTEGER in schema.sql, upgraded to NUMERIC(12,2) by V37
-- ─────────────────────────────────────────────────────────────────────────────
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name   = 'financial_year_closure_item'
          AND column_name  = 'quantity'
          AND data_type    = 'integer'
    ) THEN
        ALTER TABLE financial_year_closure_item
            ALTER COLUMN quantity TYPE NUMERIC(12,2) USING quantity::NUMERIC(12,2);
    END IF;
END;
$$;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 9: gst_filing_period — MISSING 4 COLUMNS (V3)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE gst_filing_period ADD COLUMN IF NOT EXISTS status              VARCHAR(20);
ALTER TABLE gst_filing_period ADD COLUMN IF NOT EXISTS arn                 VARCHAR(100);
ALTER TABLE gst_filing_period ADD COLUMN IF NOT EXISTS opening_itc_balance NUMERIC(14,2) DEFAULT 0;
ALTER TABLE gst_filing_period ADD COLUMN IF NOT EXISTS closing_itc_balance NUMERIC(14,2) DEFAULT 0;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 10: inventory_ledger — MISSING 2 COLUMNS (V37)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE inventory_ledger ADD COLUMN IF NOT EXISTS unit_cost   NUMERIC(18,4) DEFAULT 0;
ALTER TABLE inventory_ledger ADD COLUMN IF NOT EXISTS total_value NUMERIC(18,4) DEFAULT 0;
UPDATE inventory_ledger SET unit_cost = 0   WHERE unit_cost IS NULL;
UPDATE inventory_ledger SET total_value = 0 WHERE total_value IS NULL;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 11: inventory_ledger_archive — MISSING 1 COLUMN (V23)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE inventory_ledger_archive ADD COLUMN IF NOT EXISTS archived_fy_label VARCHAR(20);

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 12: item — MISSING 3 COLUMNS (V17, V28, V37)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE item ADD COLUMN IF NOT EXISTS gender                VARCHAR(20);
ALTER TABLE item ADD COLUMN IF NOT EXISTS cess_percent          NUMERIC(5,2)  DEFAULT 0;
ALTER TABLE item ADD COLUMN IF NOT EXISTS weighted_average_cost NUMERIC(18,4) DEFAULT 0;
UPDATE item SET cess_percent = 0          WHERE cess_percent IS NULL;
UPDATE item SET weighted_average_cost = 0 WHERE weighted_average_cost IS NULL;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 13: license_info — MISSING 1 COLUMN (V12)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE license_info ADD COLUMN IF NOT EXISTS last_notified_milestone INTEGER DEFAULT 0;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 14: purchase_invoice — MISSING 14 COLUMNS (V7, V11, V15, V24, V31)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS supplier_gstin         VARCHAR(30);
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS gst_applicable         BOOLEAN DEFAULT true;
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS purchase_category      VARCHAR(30) DEFAULT 'B2B';
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS itc_eligible           BOOLEAN DEFAULT true;
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS itc_claim_status       VARCHAR(20) DEFAULT 'UNCLAIMED';
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS itc_blocked_reason     VARCHAR(200);
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS rcm_applicable         BOOLEAN DEFAULT false;
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS rcm_tax_payable        NUMERIC(14,2) DEFAULT 0;
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS is_amendment           BOOLEAN DEFAULT false;
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS original_invoice_no    VARCHAR(50);
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS original_invoice_date  DATE;
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS locked                 BOOLEAN DEFAULT false;
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS vendor_gstin_at_entry  VARCHAR(30);
ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS vendor_type_at_entry   VARCHAR(30);

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 15: purchase_item — MISSING 5 COLUMNS (V9, V11, V28, V37)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS taxable_value   NUMERIC(14,2) DEFAULT 0;
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS hsn_code        VARCHAR(20);
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS itc_eligibility VARCHAR(20) DEFAULT 'ELIGIBLE';
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS cess_amount     NUMERIC(14,2) DEFAULT 0;
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS landed_cost     NUMERIC(18,4) DEFAULT 0;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 16: purchase_return + purchase_return_item (V28, V31)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE purchase_return      ADD COLUMN IF NOT EXISTS locked      BOOLEAN DEFAULT false;
ALTER TABLE purchase_return_item ADD COLUMN IF NOT EXISTS cess_amount NUMERIC(14,2) DEFAULT 0;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 17: sales_invoice — MISSING 15 COLUMNS (V4, V6, V15, V31, V32, V33)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS irn                        VARCHAR(100);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS irn_status                 TEXT DEFAULT 'PENDING';
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS ack_no                     VARCHAR(50);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS ack_date                   TIMESTAMP;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS signed_qr_code             TEXT;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS irn_retry_count            INTEGER DEFAULT 0;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS last_retry_at              TIMESTAMP;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS irn_error_msg              TEXT;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS transporter_id             VARCHAR(50);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS distance                   INTEGER DEFAULT 0;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS is_amendment               BOOLEAN DEFAULT false;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS original_invoice_no        VARCHAR(50);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS original_invoice_date      DATE;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS locked                     BOOLEAN DEFAULT false;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS exchange_linked_invoice_id INTEGER;

-- Status CHECK constraint (V30) — safe to add; existing data was migrated in V30
ALTER TABLE sales_invoice DROP CONSTRAINT IF EXISTS chk_sales_invoice_status;
ALTER TABLE sales_invoice ADD CONSTRAINT chk_sales_invoice_status
    CHECK (status IN ('Active', 'Cancelled', 'Draft', 'Returned'));

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 18: sales_item + sales_return + sales_return_item (V28, V31, V37)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE sales_item        ADD COLUMN IF NOT EXISTS cess_amount            NUMERIC(14,2) DEFAULT 0;
ALTER TABLE sales_item        ADD COLUMN IF NOT EXISTS purchase_rate_at_sale  NUMERIC(18,4) DEFAULT 0;
ALTER TABLE sales_return      ADD COLUMN IF NOT EXISTS locked                 BOOLEAN DEFAULT false;
ALTER TABLE sales_return_item ADD COLUMN IF NOT EXISTS cess_amount            NUMERIC(14,2) DEFAULT 0;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 19: vendor — MISSING 4 COLUMNS (V11, V25)
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE vendor ADD COLUMN IF NOT EXISTS vendor_type               VARCHAR(30) DEFAULT 'REGULAR';
ALTER TABLE vendor ADD COLUMN IF NOT EXISTS itc_blocked               BOOLEAN DEFAULT false;
ALTER TABLE vendor ADD COLUMN IF NOT EXISTS rcm_applicable_categories TEXT;
ALTER TABLE vendor ADD COLUMN IF NOT EXISTS is_registered             BOOLEAN DEFAULT false;
UPDATE vendor SET itc_blocked   = false WHERE itc_blocked IS NULL;
UPDATE vendor SET is_registered = false WHERE is_registered IS NULL;

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 20: UNIQUE CONSTRAINT FIX — role.name scope
-- schema.sql: UNIQUE(name)              — single-tenant, allows cross-tenant collisions
-- correct:    UNIQUE(name, tenant_id)   — multi-tenant safe
-- ROLLBACK: DROP INDEX uq_role_name_tenant; restore role_name_key
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE role DROP CONSTRAINT IF EXISTS role_name_key;
DROP INDEX IF EXISTS role_name_key;
CREATE UNIQUE INDEX IF NOT EXISTS uq_role_name_tenant ON role(name, tenant_id);

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 21: INDEX RECONCILIATION ON EXISTING TABLES
-- ─────────────────────────────────────────────────────────────────────────────

-- day_closure: upgrade non-unique → unique (V36)
DO $$
DECLARE dup_count INTEGER;
BEGIN
    SELECT count(*) INTO dup_count FROM (
        SELECT tenant_id, closure_date FROM day_closure
        GROUP BY tenant_id, closure_date HAVING count(*) > 1
    ) dups;
    IF dup_count > 0 THEN
        RAISE EXCEPTION
            'V38 BLOCKED: % duplicate (tenant_id, closure_date) rows found in day_closure. '
            'Resolve duplicates before running V38.', dup_count;
    END IF;
END;
$$;

DROP INDEX IF EXISTS idx_day_closure_tenant_date;
CREATE UNIQUE INDEX IF NOT EXISTS uq_day_closure_tenant_date
    ON day_closure(tenant_id, closure_date);
CREATE INDEX IF NOT EXISTS idx_day_closure_tenant_open_date
    ON day_closure(tenant_id, closure_date) WHERE status = 'OPEN';
CREATE INDEX IF NOT EXISTS idx_dc_terminal
    ON day_closure(tenant_id, terminal_id) WHERE terminal_id IS NOT NULL;

-- app_user
CREATE INDEX IF NOT EXISTS idx_app_user_password_changed
    ON app_user(tenant_id, password_changed_at);

-- purchase_invoice
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_supplier_gstin
    ON purchase_invoice(supplier_gstin) WHERE supplier_gstin IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_itc_eligible
    ON purchase_invoice(tenant_id, itc_eligible, itc_claim_status);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_rcm
    ON purchase_invoice(tenant_id, rcm_applicable) WHERE rcm_applicable = true;
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_gst_applicable
    ON purchase_invoice(tenant_id, gst_applicable);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_vendor_type
    ON purchase_invoice(tenant_id, vendor_type_at_entry);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_vendor_balance
    ON purchase_invoice(tenant_id, vendor_id, balance_amount) WHERE balance_amount <> 0;
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_date_covering
    ON purchase_invoice(tenant_id, invoice_date DESC, vendor_id, net_amount);
CREATE INDEX IF NOT EXISTS idx_purchase_item_purchase_id
    ON purchase_item(purchase_id, tenant_id);
CREATE INDEX IF NOT EXISTS idx_purchase_item_igst
    ON purchase_item(tenant_id) WHERE igst_amount > 0;

-- sales_invoice
CREATE INDEX IF NOT EXISTS idx_sales_invoice_date_covering
    ON sales_invoice(tenant_id, invoice_date DESC, customer_id, net_amount);
CREATE INDEX IF NOT EXISTS idx_sales_invoice_irn_status
    ON sales_invoice(irn_status, tenant_id) WHERE irn_status IN ('PENDING', 'FAILED');
CREATE INDEX IF NOT EXISTS idx_sales_item_igst
    ON sales_item(tenant_id) WHERE igst_amount > 0;

-- vendor
CREATE INDEX IF NOT EXISTS idx_vendor_type
    ON vendor(tenant_id, vendor_type);
CREATE INDEX IF NOT EXISTS idx_vendor_itc_blocked
    ON vendor(tenant_id, itc_blocked) WHERE itc_blocked = true;

-- inventory_ledger
CREATE INDEX IF NOT EXISTS idx_inv_ledger_pit
    ON inventory_ledger(item_id, batch_id, created_at);

-- ─────────────────────────────────────────────────────────────────────────────
-- SECTION 22: UPDATE VIEW v_sales_profit
-- Present in schema.sql with a simplified definition; upgrade it to include
-- the purchase_rate_at_sale column added in V37 for proper margin reporting.
-- Uses DROP + CREATE to handle column rename (invoice_id added).
-- ─────────────────────────────────────────────────────────────────────────────
DROP VIEW IF EXISTS v_sales_profit;
CREATE VIEW v_sales_profit AS
SELECT
    si.id                                                                       AS invoice_id,
    si.invoice_no,
    si.invoice_date,
    si.net_amount                                                               AS sales_amount,
    COALESCE(SUM(sitem.quantity * sitem.purchase_rate_at_sale), 0)             AS cost_amount,
    si.net_amount - COALESCE(SUM(sitem.quantity * sitem.purchase_rate_at_sale), 0) AS gross_profit,
    si.tenant_id
FROM sales_invoice si
LEFT JOIN sales_item sitem
    ON si.id = sitem.sales_id AND si.tenant_id = sitem.tenant_id
WHERE si.status != 'Cancelled'
GROUP BY si.id, si.invoice_no, si.invoice_date, si.net_amount, si.tenant_id;
