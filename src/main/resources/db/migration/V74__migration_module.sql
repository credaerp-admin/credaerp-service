-- V74: Legacy Migration Module & Opening Balance Accounts

INSERT INTO gl_account_template (code, name, account_type) VALUES
    ('OPENING_BALANCE_EQUITY', 'Opening Balance Equity', 'EQUITY'),
    ('INVENTORY_ASSET', 'Inventory Asset (Stock on Hand)', 'ASSET')
ON CONFLICT (code) DO NOTHING;

DO $$ 
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM gl_account WHERE tenant_id IS NOT NULL LOOP
        PERFORM set_config('app.tenant_id', t_id::text, true);

        -- 1. Create Opening Balance Equity and Inventory Asset accounts for safe migration
        INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
        VALUES (t_id, 'OPENING_BALANCE_EQUITY', 'Opening Balance Equity', 'EQUITY', TRUE)
        ON CONFLICT (tenant_id, code) DO NOTHING;

        INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
        VALUES (t_id, 'INVENTORY_ASSET', 'Inventory Asset (Stock on Hand)', 'ASSET', TRUE)
        ON CONFLICT (tenant_id, code) DO NOTHING;
    END LOOP;
END $$;

-- 2. Create Migration Job Table for idempotency
CREATE TABLE IF NOT EXISTS migration_job (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL,
    migration_uuid VARCHAR(100) UNIQUE NOT NULL,
    job_type VARCHAR(50) NOT NULL, -- 'OPENING_STOCK', 'MASTERS', 'BALANCES'
    status VARCHAR(20) NOT NULL, -- 'PENDING', 'COMPLETED', 'FAILED'
    records_processed INTEGER DEFAULT 0,
    records_failed INTEGER DEFAULT 0,
    total_value NUMERIC(18,2) DEFAULT 0,
    notes TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP,
    created_by INTEGER
);

CREATE INDEX IF NOT EXISTS idx_migration_job_uuid ON migration_job(migration_uuid);
