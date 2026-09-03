-- V71: QRMP action traceability
-- Tracks what the taxpayer actually did on the GST portal for optional/variable
-- QRMP activities: IFF for M1/M2 and PMT-06 monthly payment challans.

CREATE TABLE IF NOT EXISTS gst_qrmp_action_log (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    gstin TEXT NOT NULL,
    quarter_period TEXT NOT NULL,          -- ArogyaPOS period, e.g. 2026-Q1
    action_month VARCHAR(7) NOT NULL,      -- Calendar month, e.g. 2026-04
    action_type VARCHAR(20) NOT NULL,      -- IFF, PMT06
    status VARCHAR(30) NOT NULL,           -- GENERATED, FILED, SKIPPED, PAID, PARTIAL_PAID, EXCESS_PAID, NO_PAYMENT, RECONCILED
    method VARCHAR(20),                    -- SAM, FSM, NOT_APPLICABLE
    calculated_amount NUMERIC(14,2),       -- ArogyaPOS books-derived expected amount
    portal_amount NUMERIC(14,2),           -- GST portal expected/target amount before payment, if different
    paid_amount NUMERIC(14,2),             -- Actual deposited amount recorded by user
    variance_amount NUMERIC(14,2),         -- paid_amount - calculated_amount
    portal_variance_amount NUMERIC(14,2),  -- paid_amount - portal_amount
    reference_no TEXT,                     -- ARN for IFF; CPIN/CIN/challan reference for PMT-06
    action_date DATE DEFAULT CURRENT_DATE,
    notes TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_gst_qrmp_action_type CHECK (action_type IN ('IFF', 'PMT06')),
    CONSTRAINT chk_gst_qrmp_action_status CHECK (status IN ('GENERATED', 'FILED', 'SKIPPED', 'PAID', 'PARTIAL_PAID', 'EXCESS_PAID', 'NO_PAYMENT', 'RECONCILED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_gst_qrmp_action_log_month_type
    ON gst_qrmp_action_log (tenant_id, gstin, quarter_period, action_month, action_type);

CREATE INDEX IF NOT EXISTS idx_gst_qrmp_action_log_quarter
    ON gst_qrmp_action_log (tenant_id, quarter_period, action_type, status);
