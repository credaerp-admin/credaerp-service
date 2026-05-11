-- P0_011_gst_multi_vertical_compliance.sql
-- Multi-vertical GST compliance: ITC, RCM, Composition, Unregistered vendor handling
-- Ensures 100% correctness for registered/unregistered/mixed scenarios

-- ======================================================
-- 1. VENDOR TABLE: Explicit vendor type and GST status
-- ======================================================

ALTER TABLE vendor ADD COLUMN IF NOT EXISTS vendor_type VARCHAR(30) DEFAULT 'REGULAR';
-- Values: REGULAR, COMPOSITION, UNREGISTERED, SEZ, CONSUMER

ALTER TABLE vendor ADD COLUMN IF NOT EXISTS itc_blocked BOOLEAN DEFAULT FALSE;
-- True if vendor is composition or unregistered (ITC not allowed)

ALTER TABLE vendor ADD COLUMN IF NOT EXISTS rcm_applicable_categories TEXT;
-- Comma-separated categories where RCM applies (e.g., "goods_transport,security,legal")

COMMENT ON COLUMN vendor.vendor_type IS 'REGULAR=Normal GST, COMPOSITION=Composition dealer, UNREGISTERED=No GSTIN, SEZ=Special Economic Zone, CONSUMER=End user';

-- ======================================================
-- 2. PURCHASE INVOICE: Enhanced compliance fields
-- ======================================================

ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS vendor_gstin_at_entry VARCHAR(20);
-- Snapshot of vendor GSTIN at time of entry (for audit)

ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS vendor_type_at_entry VARCHAR(30);
-- Snapshot of vendor type at time of entry

ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS gst_applicable BOOLEAN DEFAULT TRUE;
-- Whether GST applies to this invoice (for non-GST users)

ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS rcm_applicable BOOLEAN DEFAULT FALSE;
-- Reverse Charge Mechanism applicable

ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS rcm_tax_payable DECIMAL(14,2) DEFAULT 0;
-- Tax amount payable under RCM (reported in 3B 3.1d)

ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS itc_eligible BOOLEAN DEFAULT TRUE;
-- Derived: false if vendor is unregistered/composition

ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS itc_blocked_reason VARCHAR(100);
-- Reason why ITC is blocked

ALTER TABLE purchase_invoice ADD COLUMN IF NOT EXISTS purchase_category VARCHAR(50);
-- Category for RCM determination (goods_transport, security, legal, etc.)

-- ======================================================
-- 3. PURCHASE ITEM: Per-line ITC tracking
-- ======================================================

ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS hsn_code VARCHAR(15);
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS itc_eligibility VARCHAR(30) DEFAULT 'ELIGIBLE';
-- Values: ELIGIBLE, INELIGIBLE, RCM, BLOCKED
-- Already has itc_blocked_reason but adding explicit status

ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS taxable_value DECIMAL(12,2) DEFAULT 0;
-- Explicit taxable value column (net_amount - tax_amount)

-- ======================================================
-- 4. COMPANY SETTINGS: GST mode toggle
-- ======================================================

ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS gst_mode_enabled BOOLEAN DEFAULT TRUE;
-- Master switch: if false, no GST calculation/filing

ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS rcm_enabled BOOLEAN DEFAULT FALSE;
-- Whether RCM handling is enabled for this business

ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS auto_block_composition_itc BOOLEAN DEFAULT TRUE;
-- Auto-block ITC for composition vendors

-- ======================================================
-- 5. INDEXES for compliance queries
-- ======================================================

CREATE INDEX IF NOT EXISTS idx_purchase_invoice_vendor_type ON purchase_invoice(tenant_id, vendor_type_at_entry);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_itc_eligible ON purchase_invoice(tenant_id, itc_eligible);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_rcm ON purchase_invoice(tenant_id, rcm_applicable);
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_gst_applicable ON purchase_invoice(tenant_id, gst_applicable);
CREATE INDEX IF NOT EXISTS idx_vendor_type ON vendor(tenant_id, vendor_type);
CREATE INDEX IF NOT EXISTS idx_vendor_itc_blocked ON vendor(tenant_id, itc_blocked);

-- ======================================================
-- 6. BACKFILL: Derive vendor_type from existing data
-- ======================================================

UPDATE vendor SET vendor_type = 'COMPOSITION', itc_blocked = TRUE
WHERE gst_registration_type = 'COMPOSITION' AND tenant_id = 1;

UPDATE vendor SET vendor_type = 'UNREGISTERED', itc_blocked = TRUE
WHERE (gst_no IS NULL OR gst_no = '') AND gst_registration_type = 'UNREGISTERED' AND tenant_id = 1;

UPDATE vendor SET vendor_type = 'REGULAR', itc_blocked = FALSE
WHERE gst_registration_type = 'REGISTERED' AND tenant_id = 1;

UPDATE vendor SET vendor_type = 'SEZ', itc_blocked = FALSE
WHERE gst_registration_type = 'SEZ' AND tenant_id = 1;

-- ======================================================
-- 7. BACKFILL: Derive purchase invoice compliance fields
-- ======================================================

UPDATE purchase_invoice pi
SET vendor_gstin_at_entry = v.gst_no,
    vendor_type_at_entry = COALESCE(v.vendor_type, CASE
        WHEN v.gst_registration_type = 'COMPOSITION' THEN 'COMPOSITION'
        WHEN v.gst_no IS NULL OR v.gst_no = '' THEN 'UNREGISTERED'
        ELSE 'REGULAR'
    END),
    gst_applicable = TRUE,
    itc_eligible = CASE
        WHEN v.gst_no IS NULL OR v.gst_no = '' THEN FALSE
        WHEN v.gst_registration_type = 'COMPOSITION' THEN FALSE
        ELSE TRUE
    END,
    itc_blocked_reason = CASE
        WHEN v.gst_no IS NULL OR v.gst_no = '' THEN 'Vendor unregistered - no GSTIN'
        WHEN v.gst_registration_type = 'COMPOSITION' THEN 'Composition dealer - ITC not allowed'
        ELSE NULL
    END
FROM vendor v
WHERE pi.vendor_id = v.id AND pi.tenant_id = v.tenant_id
  AND (pi.vendor_gstin_at_entry IS NULL OR pi.itc_eligible IS NULL);

-- For purchases without vendor (direct/cash purchases)
UPDATE purchase_invoice
SET vendor_type_at_entry = 'UNREGISTERED',
    gst_applicable = TRUE,
    itc_eligible = FALSE,
    itc_blocked_reason = 'No vendor linked - direct purchase'
WHERE vendor_id <= 0 AND (vendor_type_at_entry IS NULL OR itc_eligible IS NULL);

-- ======================================================
-- 8. BACKFILL: Derive purchase item taxable_value
-- ======================================================

UPDATE purchase_item
SET taxable_value = net_amount - tax_amount
WHERE taxable_value = 0 AND net_amount > 0;

UPDATE purchase_item pi_item
SET itc_eligibility = CASE
    WHEN pi.itc_eligible = FALSE THEN 'INELIGIBLE'
    WHEN pi.is_reverse_charge = TRUE THEN 'RCM'
    ELSE 'ELIGIBLE'
END
FROM purchase_invoice pi
WHERE pi_item.purchase_id = pi.id AND pi_item.tenant_id = pi.tenant_id
  AND (pi_item.itc_eligibility IS NULL OR pi_item.itc_eligibility = '');
