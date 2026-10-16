INSERT INTO gl_account_template (code, name, account_type)
VALUES ('CUSTOMER_ADVANCE', 'Customer Advances / Advance Order Liability', 'LIABILITY')
ON CONFLICT (code) DO UPDATE
SET name = EXCLUDED.name,
    account_type = EXCLUDED.account_type;

DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM gl_account WHERE tenant_id IS NOT NULL
    LOOP
        PERFORM set_config('app.tenant_id', t_id::text, true);

        INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
        VALUES (t_id, 'CUSTOMER_ADVANCE', 'Customer Advances / Advance Order Liability', 'LIABILITY', TRUE)
        ON CONFLICT (tenant_id, code) DO NOTHING;
    END LOOP;

    IF NOT EXISTS (SELECT 1 FROM gl_account WHERE tenant_id = 1 AND code = 'CUSTOMER_ADVANCE') THEN
        PERFORM set_config('app.tenant_id', '1', true);
        INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
        VALUES (1, 'CUSTOMER_ADVANCE', 'Customer Advances / Advance Order Liability', 'LIABILITY', TRUE)
        ON CONFLICT (tenant_id, code) DO NOTHING;
    END IF;
END;
$$ LANGUAGE plpgsql;

CREATE TABLE IF NOT EXISTS advance_order_refund (
    id BIGSERIAL PRIMARY KEY,
    advance_order_id INTEGER NOT NULL REFERENCES advance_order(id) ON DELETE CASCADE,
    customer_id INTEGER REFERENCES customer(id),
    refund_no VARCHAR(80) NOT NULL,
    refund_date TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    amount NUMERIC(12,2) NOT NULL,
    refund_mode VARCHAR(50) NOT NULL,
    external_reference_no VARCHAR(120),
    reason TEXT,
    created_by INTEGER REFERENCES app_user(id),
    tenant_id INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_advance_order_refund_amount CHECK (amount > 0),
    CONSTRAINT uq_advance_order_refund_no UNIQUE (tenant_id, refund_no),
    CONSTRAINT uq_advance_order_refund_order UNIQUE (tenant_id, advance_order_id)
);

CREATE INDEX IF NOT EXISTS idx_advance_order_refund_order
    ON advance_order_refund(tenant_id, advance_order_id);

CREATE INDEX IF NOT EXISTS idx_advance_order_refund_date
    ON advance_order_refund(tenant_id, refund_date);
