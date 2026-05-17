-- Migration to add snapshotting capabilities for inventory and tax digests upon Day Closure.
-- This ensures historical audit readiness for stock positions and tax compliance.

CREATE TABLE IF NOT EXISTS day_closure_stock_snapshot (
    id BIGSERIAL PRIMARY KEY,
    closure_id INTEGER REFERENCES day_closure(id),
    item_id INTEGER REFERENCES item(id),
    batch_id INTEGER REFERENCES item_batch(id),
    quantity DECIMAL(12,2) NOT NULL,
    valuation DECIMAL(14,2) DEFAULT 0,
    tenant_id INTEGER DEFAULT 1
);

CREATE INDEX IF NOT EXISTS idx_dc_stock_snapshot_closure ON day_closure_stock_snapshot(closure_id);
CREATE INDEX IF NOT EXISTS idx_dc_stock_snapshot_tenant ON day_closure_stock_snapshot(tenant_id);

CREATE TABLE IF NOT EXISTS day_closure_tax_digest (
    id SERIAL PRIMARY KEY,
    closure_id INTEGER REFERENCES day_closure(id),
    total_taxable DECIMAL(14,2) DEFAULT 0,
    total_cgst DECIMAL(14,2) DEFAULT 0,
    total_sgst DECIMAL(14,2) DEFAULT 0,
    total_igst DECIMAL(14,2) DEFAULT 0,
    invoice_count INTEGER DEFAULT 0,
    tenant_id INTEGER DEFAULT 1
);

CREATE INDEX IF NOT EXISTS idx_dc_tax_digest_closure ON day_closure_tax_digest(closure_id);
