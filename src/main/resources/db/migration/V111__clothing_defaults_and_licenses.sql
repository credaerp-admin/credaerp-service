-- ============================================================
-- V111 — Clothing Default Apparel GST Slab & Retail/Wholesale License Fields
--   1. Defaults Apparel Dynamic GST Slab to enabled (2500.00, 5.00%, 12.00%)
--   2. Adds udyam_no (MSME / Udyam Registration) & trade_license_no (Shop Act / Municipal)
-- ============================================================

ALTER TABLE company_settings
    ADD COLUMN IF NOT EXISTS udyam_no VARCHAR(50),
    ADD COLUMN IF NOT EXISTS trade_license_no VARCHAR(80);

ALTER TABLE company_settings
    ALTER COLUMN apparel_gst_slab_enabled SET DEFAULT TRUE,
    ALTER COLUMN apparel_slab_threshold SET DEFAULT 2500.00,
    ALTER COLUMN apparel_lower_tax_percent SET DEFAULT 5.00,
    ALTER COLUMN apparel_higher_tax_percent SET DEFAULT 12.00;

UPDATE company_settings cs
SET apparel_gst_slab_enabled = TRUE,
    apparel_slab_threshold = COALESCE(NULLIF(cs.apparel_slab_threshold, 0), 2500.00),
    apparel_lower_tax_percent = COALESCE(NULLIF(cs.apparel_lower_tax_percent, 0), 5.00),
    apparel_higher_tax_percent = CASE
        WHEN cs.apparel_gst_slab_enabled = FALSE THEN 12.00
        ELSE COALESCE(NULLIF(cs.apparel_higher_tax_percent, 0), 12.00)
    END
FROM business_profile bp
WHERE bp.tenant_id = cs.tenant_id
  AND UPPER(COALESCE(bp.vertical, '')) = 'CLOTHING'
  AND cs.apparel_gst_slab_enabled = FALSE;
