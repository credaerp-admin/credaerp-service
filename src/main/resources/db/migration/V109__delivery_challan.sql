-- ============================================================
-- V109 — Delivery Challan Module
-- CredaERP Phase 6 | Clothing & Retail Verticals
--
-- A Delivery Challan is a non-fiscal dispatch document used in
-- B2B clothing trade to accompany goods for approval/return.
-- It is NOT a tax invoice; GST is settled on the final
-- confirmed invoice raised against one or more challans.
--
-- Table: delivery_challan        — header record
-- Table: delivery_challan_item   — line items
-- ============================================================

-- ── delivery_challan ───────────────────────────────────────────────────────

CREATE TABLE IF NOT EXISTS delivery_challan (
    id                      SERIAL PRIMARY KEY,
    tenant_id               INTEGER NOT NULL DEFAULT 1,

    -- Challan reference
    challan_no              TEXT NOT NULL,                   -- e.g. DC/2024-25/0001
    challan_date            DATE NOT NULL DEFAULT CURRENT_DATE,
    challan_type            TEXT NOT NULL DEFAULT 'APPROVAL' -- APPROVAL | RETURN | JOB_WORK
                                CHECK (challan_type IN ('APPROVAL', 'RETURN', 'JOB_WORK', 'OTHER')),

    -- Party details
    customer_id             INTEGER
                                REFERENCES customer(id) ON DELETE SET NULL,
    customer_name           TEXT NOT NULL DEFAULT '',        -- denormalised snapshot
    customer_gstin          TEXT,
    ship_to_address         TEXT,                            -- free-form address

    -- Transport
    transporter_name        TEXT,
    vehicle_no              TEXT,
    lr_no                   TEXT,                            -- LR / GR number
    dispatch_through        TEXT,                            -- courier name, etc.

    -- Status lifecycle:
    -- DRAFT → DISPATCHED → (PARTIALLY_INVOICED | INVOICED | RETURNED | CANCELLED)
    status                  TEXT NOT NULL DEFAULT 'DRAFT'
                                CHECK (status IN ('DRAFT', 'DISPATCHED', 'PARTIALLY_INVOICED',
                                                  'INVOICED', 'RETURNED', 'CANCELLED')),

    -- Link to final sale invoice (when settled)
    sale_id                 INTEGER
                                REFERENCES sales_invoice(id) ON DELETE SET NULL,

    -- GST
    gst_treatment           TEXT DEFAULT 'UNREGISTERED',    -- matches customer GST type
    place_of_supply         TEXT,                           -- state code

    -- Totals (computed at save time for reporting)
    total_qty               NUMERIC(12, 3) NOT NULL DEFAULT 0,
    total_value             NUMERIC(14, 2) NOT NULL DEFAULT 0,

    notes                   TEXT,
    printed_at              TIMESTAMPTZ,
    created_by              TEXT NOT NULL DEFAULT '',
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    -- Unique challan number per tenant
    CONSTRAINT uq_challan_no_tenant UNIQUE (tenant_id, challan_no)
);

-- ── delivery_challan_item ──────────────────────────────────────────────────

CREATE TABLE IF NOT EXISTS delivery_challan_item (
    id                      SERIAL PRIMARY KEY,
    challan_id              INTEGER NOT NULL
                                REFERENCES delivery_challan(id) ON DELETE CASCADE,
    tenant_id               INTEGER NOT NULL DEFAULT 1,

    -- Item linkage
    item_id                 INTEGER NOT NULL
                                REFERENCES item(id) ON DELETE RESTRICT,
    variant_id              INTEGER
                                REFERENCES item_variant(id) ON DELETE SET NULL,

    -- Snapshot for print (denormalised)
    item_name               TEXT NOT NULL DEFAULT '',
    variant_name            TEXT,
    barcode                 TEXT,
    hsn_code                TEXT,

    -- Quantity
    qty                     NUMERIC(12, 3) NOT NULL DEFAULT 1,
    unit_code               TEXT NOT NULL DEFAULT 'PCS',

    -- Price (non-fiscal — may differ from invoice)
    rate                    NUMERIC(12, 2) NOT NULL DEFAULT 0,
    amount                  NUMERIC(14, 2) NOT NULL DEFAULT 0,  -- qty * rate

    -- GST (informational only — not charged on challan)
    tax_percent             NUMERIC(5, 2) NOT NULL DEFAULT 0,

    -- How many units have been settled on a tax invoice
    invoiced_qty            NUMERIC(12, 3) NOT NULL DEFAULT 0,
    returned_qty            NUMERIC(12, 3) NOT NULL DEFAULT 0,

    sort_order              INTEGER NOT NULL DEFAULT 0,

    CONSTRAINT chk_challan_item_qty CHECK (qty > 0),
    CONSTRAINT chk_challan_item_invoiced CHECK (invoiced_qty >= 0),
    CONSTRAINT chk_challan_item_returned CHECK (returned_qty >= 0)
);

-- ── Indexes ────────────────────────────────────────────────────────────────

CREATE INDEX IF NOT EXISTS idx_dc_tenant_date
    ON delivery_challan (tenant_id, challan_date DESC);

CREATE INDEX IF NOT EXISTS idx_dc_tenant_customer
    ON delivery_challan (tenant_id, customer_id);

CREATE INDEX IF NOT EXISTS idx_dc_tenant_status
    ON delivery_challan (tenant_id, status);

CREATE INDEX IF NOT EXISTS idx_dci_challan
    ON delivery_challan_item (challan_id);

CREATE INDEX IF NOT EXISTS idx_dci_item
    ON delivery_challan_item (item_id, variant_id);

-- ── Trigger: updated_at auto-refresh ──────────────────────────────────────

CREATE OR REPLACE FUNCTION update_delivery_challan_updated_at()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_dc_updated_at
    BEFORE UPDATE ON delivery_challan
    FOR EACH ROW EXECUTE FUNCTION update_delivery_challan_updated_at();

-- ── Sequence helper: auto-generate challan_no per tenant per FY ───────────
-- Sequence name pattern: dc_seq_{tenant_id}_{fy_start_year}
-- Created dynamically by DeliveryChallanDAO.getNextChallanNo() at runtime.
-- No static sequence created here (tenant count is variable).

-- ── RLS: Tenant Isolation ──────────────────────────────────────────────────

ALTER TABLE delivery_challan ENABLE ROW LEVEL SECURITY;
ALTER TABLE delivery_challan_item ENABLE ROW LEVEL SECURITY;

-- Allow ALL for superuser (Flyway migration user)
CREATE POLICY dc_all_super ON delivery_challan
    USING (true)
    WITH CHECK (true);

CREATE POLICY dci_all_super ON delivery_challan_item
    USING (true)
    WITH CHECK (true);

-- App user tenant-scoped access
-- (mirrors the pattern from V55 enforce_tenant_binding — app role uses
--  current_setting('app.tenant_id') which is set by TenantContext.java)
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'pos_app') THEN
        CREATE POLICY dc_tenant_isolation ON delivery_challan
            AS RESTRICTIVE
            FOR ALL
            TO pos_app
            USING (tenant_id = current_setting('app.tenant_id', true)::integer)
            WITH CHECK (tenant_id = current_setting('app.tenant_id', true)::integer);

        CREATE POLICY dci_tenant_isolation ON delivery_challan_item
            AS RESTRICTIVE
            FOR ALL
            TO pos_app
            USING (tenant_id = current_setting('app.tenant_id', true)::integer)
            WITH CHECK (tenant_id = current_setting('app.tenant_id', true)::integer);
    END IF;
END $$;

-- ── Comments ───────────────────────────────────────────────────────────────

COMMENT ON TABLE delivery_challan IS
    'Non-fiscal dispatch document for goods sent for approval/return in clothing trade (Phase 6).';
COMMENT ON TABLE delivery_challan_item IS
    'Line items for delivery_challan. Tracks qty dispatched, invoiced, and returned.';
COMMENT ON COLUMN delivery_challan.challan_type IS
    'APPROVAL=goods sent for customer approval, RETURN=goods returned, JOB_WORK=sent to job worker';
COMMENT ON COLUMN delivery_challan.status IS
    'DRAFT=not yet dispatched, DISPATCHED=goods sent, PARTIALLY_INVOICED=some items invoiced, INVOICED=fully settled on a tax invoice, RETURNED=all goods returned, CANCELLED=voided';
