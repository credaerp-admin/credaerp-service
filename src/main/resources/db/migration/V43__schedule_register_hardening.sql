-- =============================================================================
-- V43: Schedule H / H1 / X Statutory Register Hardening
-- Drugs & Cosmetics Rules, 1945 — Rule 65 & 65-A compliance
-- =============================================================================
-- LEGAL BASIS:
--   Schedule H1 (Rule 65-A): Patient name + address + doctor MCI reg no + Rx date mandatory.
--   Schedule X / Narcotics (Rule 65): Doctor address + running balance + 2-year minimum retention.
--   Physical deletion of register records is statutorily prohibited — enforced by DB rule.
-- =============================================================================

-- ─────────────────────────────────────────────────────────────────────────────
-- 1. ADD PRESCRIPTION FIELDS TO sales_invoice
--    Required to capture H1/X prescription metadata at point of sale.
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE sales_invoice
    ADD COLUMN IF NOT EXISTS rx_number         VARCHAR(100),
    ADD COLUMN IF NOT EXISTS prescription_date DATE,
    ADD COLUMN IF NOT EXISTS patient_name      VARCHAR(200),
    ADD COLUMN IF NOT EXISTS patient_age       INTEGER,
    ADD COLUMN IF NOT EXISTS patient_gender    VARCHAR(10);

-- ─────────────────────────────────────────────────────────────────────────────
-- 2. HARDEN h1_dispensing_register
--    Add legally required columns for full Rule 65-A compliance.
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE h1_dispensing_register
    ADD COLUMN IF NOT EXISTS rx_number          VARCHAR(100),
    ADD COLUMN IF NOT EXISTS prescription_date  DATE,
    ADD COLUMN IF NOT EXISTS patient_name       VARCHAR(200),
    ADD COLUMN IF NOT EXISTS patient_age        INTEGER,
    ADD COLUMN IF NOT EXISTS patient_gender     VARCHAR(10),
    ADD COLUMN IF NOT EXISTS drug_schedule_name VARCHAR(10)  NOT NULL DEFAULT 'H1',
    ADD COLUMN IF NOT EXISTS event_type         VARCHAR(20)  NOT NULL DEFAULT 'SALE',
    ADD COLUMN IF NOT EXISTS source_return_id   INTEGER,
    ADD COLUMN IF NOT EXISTS quantity_net       INTEGER,
    ADD COLUMN IF NOT EXISTS audit_ref          VARCHAR(120),
    ADD COLUMN IF NOT EXISTS retained_until     DATE,
    ADD COLUMN IF NOT EXISTS created_at         TIMESTAMP    DEFAULT CURRENT_TIMESTAMP;

-- Backfill retained_until for existing rows (H1 = 3-year retention)
UPDATE h1_dispensing_register
   SET retained_until = COALESCE(dispensed_at::date, CURRENT_DATE) + INTERVAL '3 years'
 WHERE retained_until IS NULL;

-- Backfill quantity_net for existing rows
UPDATE h1_dispensing_register
   SET quantity_net = quantity
 WHERE quantity_net IS NULL;

-- ─────────────────────────────────────────────────────────────────────────────
-- 3. HARDEN narcotics_register
--    Add legally required columns for Rule 65 (Schedule X) compliance.
-- ─────────────────────────────────────────────────────────────────────────────
ALTER TABLE narcotics_register
    ADD COLUMN IF NOT EXISTS rx_number          VARCHAR(100),
    ADD COLUMN IF NOT EXISTS prescription_date  DATE,
    ADD COLUMN IF NOT EXISTS patient_name       VARCHAR(200),
    ADD COLUMN IF NOT EXISTS patient_age        INTEGER,
    ADD COLUMN IF NOT EXISTS patient_gender     VARCHAR(10),
    ADD COLUMN IF NOT EXISTS drug_schedule_name VARCHAR(10)  NOT NULL DEFAULT 'X',
    ADD COLUMN IF NOT EXISTS event_type         VARCHAR(20)  NOT NULL DEFAULT 'SALE',
    ADD COLUMN IF NOT EXISTS source_return_id   INTEGER,
    ADD COLUMN IF NOT EXISTS quantity_net       INTEGER,
    ADD COLUMN IF NOT EXISTS audit_ref          VARCHAR(120),
    ADD COLUMN IF NOT EXISTS retained_until     DATE,
    ADD COLUMN IF NOT EXISTS created_at         TIMESTAMP    DEFAULT CURRENT_TIMESTAMP;

-- Backfill retained_until for existing rows (X/Narcotics = 5-year retention)
UPDATE narcotics_register
   SET retained_until = COALESCE(dispensed_at::date, CURRENT_DATE) + INTERVAL '5 years'
 WHERE retained_until IS NULL;

-- Backfill quantity_net for existing rows
UPDATE narcotics_register
   SET quantity_net = quantity
 WHERE quantity_net IS NULL;

-- ─────────────────────────────────────────────────────────────────────────────
-- 4. PHYSICAL IMMUTABILITY — Prohibit DELETE on statutory registers
--    Under Drugs & Cosmetics Rules, dispensing records must be preserved.
--    This rule silently blocks any DELETE attempt at the DB level.
-- ─────────────────────────────────────────────────────────────────────────────
DO $$
BEGIN
    -- Drop if exists to allow re-run safety
    DROP RULE IF EXISTS no_delete_h1_register ON h1_dispensing_register;
    DROP RULE IF EXISTS no_delete_narcotics_register ON narcotics_register;
END $$;

CREATE RULE no_delete_h1_register AS
    ON DELETE TO h1_dispensing_register DO INSTEAD NOTHING;

CREATE RULE no_delete_narcotics_register AS
    ON DELETE TO narcotics_register DO INSTEAD NOTHING;

-- ─────────────────────────────────────────────────────────────────────────────
-- 5. RETENTION POLICY VIEW
--    Surfaces register entries where retention period has elapsed.
--    Used by operators for periodic compliance review — never auto-purges.
-- ─────────────────────────────────────────────────────────────────────────────
CREATE OR REPLACE VIEW v_register_retention_due AS
    SELECT
        'H1'          AS register_type,
        h.id,
        h.tenant_id,
        h.sale_invoice_id,
        h.item_name,
        h.dispensed_at,
        h.retained_until,
        h.record_status
    FROM h1_dispensing_register h
    WHERE h.retained_until < CURRENT_DATE
      AND h.record_status  = 'Active'
    UNION ALL
    SELECT
        'NARCOTICS'   AS register_type,
        n.id,
        n.tenant_id,
        n.sale_invoice_id,
        n.item_name,
        n.dispensed_at,
        n.retained_until,
        n.record_status
    FROM narcotics_register n
    WHERE n.retained_until < CURRENT_DATE
      AND n.record_status  = 'Active';

-- ─────────────────────────────────────────────────────────────────────────────
-- 6. COMPLIANCE SUMMARY VIEW
--    Monthly dispensing counts per drug per schedule — for inspector reports.
-- ─────────────────────────────────────────────────────────────────────────────
CREATE OR REPLACE VIEW v_schedule_dispensing_summary AS
    SELECT
        tenant_id,
        drug_schedule_name                              AS schedule,
        DATE_TRUNC('month', dispensed_at)               AS month,
        item_name,
        SUM(CASE WHEN event_type = 'SALE'   THEN quantity_net ELSE 0 END) AS dispensed_qty,
        SUM(CASE WHEN event_type = 'RETURN' THEN ABS(quantity_net) ELSE 0 END) AS returned_qty,
        SUM(quantity_net)                               AS net_qty,
        COUNT(DISTINCT sale_invoice_id)                 AS rx_count
    FROM h1_dispensing_register
    WHERE record_status != 'Voided'
    GROUP BY tenant_id, drug_schedule_name, DATE_TRUNC('month', dispensed_at), item_name
    UNION ALL
    SELECT
        tenant_id,
        drug_schedule_name                              AS schedule,
        DATE_TRUNC('month', dispensed_at)               AS month,
        item_name,
        SUM(CASE WHEN event_type = 'SALE'   THEN quantity_net ELSE 0 END) AS dispensed_qty,
        SUM(CASE WHEN event_type = 'RETURN' THEN ABS(quantity_net) ELSE 0 END) AS returned_qty,
        SUM(quantity_net)                               AS net_qty,
        COUNT(DISTINCT sale_invoice_id)                 AS rx_count
    FROM narcotics_register
    WHERE record_status != 'Voided'
    GROUP BY tenant_id, drug_schedule_name, DATE_TRUNC('month', dispensed_at), item_name;

-- ─────────────────────────────────────────────────────────────────────────────
-- 7. PERFORMANCE INDEXES
-- ─────────────────────────────────────────────────────────────────────────────
CREATE INDEX IF NOT EXISTS idx_h1_event_type
    ON h1_dispensing_register(tenant_id, event_type, dispensed_at DESC);

CREATE INDEX IF NOT EXISTS idx_h1_retained
    ON h1_dispensing_register(tenant_id, retained_until);

CREATE INDEX IF NOT EXISTS idx_h1_schedule_name
    ON h1_dispensing_register(tenant_id, drug_schedule_name, dispensed_at DESC);

CREATE INDEX IF NOT EXISTS idx_nr_event_type
    ON narcotics_register(tenant_id, event_type, dispensed_at DESC);

CREATE INDEX IF NOT EXISTS idx_nr_retained
    ON narcotics_register(tenant_id, retained_until);

CREATE INDEX IF NOT EXISTS idx_nr_item_date
    ON narcotics_register(tenant_id, item_id, dispensed_at ASC);

CREATE INDEX IF NOT EXISTS idx_si_rx_number
    ON sales_invoice(tenant_id, rx_number)
    WHERE rx_number IS NOT NULL;
