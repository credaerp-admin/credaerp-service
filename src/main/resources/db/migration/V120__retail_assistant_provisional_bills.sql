-- Retail assistant queue foundation.
-- These records are provisional snapshots, not accounting transactions.
CREATE TABLE IF NOT EXISTS retail_assistant_bill (
    id BIGSERIAL PRIMARY KEY,
    request_id UUID NOT NULL,
    tenant_id INTEGER NOT NULL,
    device_id VARCHAR(120) NOT NULL,
    assistant_user_id VARCHAR(120),
    customer_name VARCHAR(150),
    customer_phone VARCHAR(30),
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    subtotal NUMERIC(18,4) NOT NULL DEFAULT 0,
    discount_amount NUMERIC(18,4) NOT NULL DEFAULT 0,
    net_amount NUMERIC(18,4) NOT NULL DEFAULT 0,
    notes TEXT,
    local_invoice_id INTEGER,
    local_invoice_no VARCHAR(80),
    last_error TEXT,
    captured_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    claimed_at TIMESTAMP,
    processed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_retail_assistant_bill_request UNIQUE (tenant_id, request_id),
    CONSTRAINT chk_retail_assistant_bill_status CHECK (status IN ('PENDING','CLAIMED','PROCESSING','COMPLETED','REJECTED','CANCELLED','RETRY'))
);

CREATE TABLE IF NOT EXISTS retail_assistant_bill_line (
    id BIGSERIAL PRIMARY KEY,
    bill_id BIGINT NOT NULL REFERENCES retail_assistant_bill(id) ON DELETE CASCADE,
    tenant_id INTEGER NOT NULL,
    item_id INTEGER,
    variant_id INTEGER,
    barcode VARCHAR(120),
    item_name VARCHAR(200),
    quantity NUMERIC(18,4) NOT NULL,
    mrp NUMERIC(18,4) NOT NULL DEFAULT 0,
    entered_sale_price NUMERIC(18,4) NOT NULL DEFAULT 0,
    discount_percent NUMERIC(7,4) NOT NULL DEFAULT 0,
    discount_amount NUMERIC(18,4) NOT NULL DEFAULT 0,
    net_amount NUMERIC(18,4) NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_retail_assistant_bill_line_quantity CHECK (quantity > 0),
    CONSTRAINT chk_retail_assistant_bill_line_prices CHECK (mrp >= 0 AND entered_sale_price >= 0 AND entered_sale_price <= mrp),
    CONSTRAINT chk_retail_assistant_bill_line_discount CHECK (discount_percent >= 0 AND discount_percent <= 100)
);

CREATE INDEX IF NOT EXISTS idx_retail_assistant_bill_pending
    ON retail_assistant_bill (tenant_id, status, captured_at, id);
CREATE INDEX IF NOT EXISTS idx_retail_assistant_bill_device
    ON retail_assistant_bill (tenant_id, device_id, captured_at DESC);
CREATE INDEX IF NOT EXISTS idx_retail_assistant_bill_line_bill
    ON retail_assistant_bill_line (tenant_id, bill_id, id);
