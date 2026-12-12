-- V132: preserve the planning PO reference and receipt variance history.
-- Receiving remains flexible: this does not reject extra, substituted, or
-- short-shipped goods; it makes the difference auditable.

ALTER TABLE purchase_invoice
    ADD COLUMN IF NOT EXISTS purchase_order_ref VARCHAR(50);

ALTER TABLE shortage
    ADD COLUMN IF NOT EXISTS variant_id INTEGER REFERENCES item_variant(id);

CREATE INDEX IF NOT EXISTS idx_shortage_tenant_order_variant
    ON shortage (tenant_id, order_ref, item_id, variant_id);

CREATE TABLE IF NOT EXISTS procurement_receipt_variance (
    id BIGSERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL,
    purchase_invoice_id INTEGER NOT NULL REFERENCES purchase_invoice(id),
    purchase_item_id INTEGER REFERENCES purchase_item(id),
    purchase_order_ref VARCHAR(50),
    shortage_id INTEGER REFERENCES shortage(id),
    item_id INTEGER NOT NULL REFERENCES item(id),
    variant_id INTEGER REFERENCES item_variant(id),
    ordered_quantity INTEGER NOT NULL DEFAULT 0,
    received_quantity INTEGER NOT NULL DEFAULT 0,
    allocated_quantity INTEGER NOT NULL DEFAULT 0,
    variance_type VARCHAR(40) NOT NULL,
    notes TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_receipt_variance_tenant_po
    ON procurement_receipt_variance (tenant_id, purchase_order_ref, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_receipt_variance_invoice
    ON procurement_receipt_variance (tenant_id, purchase_invoice_id);
