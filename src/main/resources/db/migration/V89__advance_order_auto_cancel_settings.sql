CREATE TABLE IF NOT EXISTS tenant_advance_order_settings (
    tenant_id INTEGER PRIMARY KEY,
    auto_cancel_unpaid_days INTEGER NOT NULL DEFAULT 5 CHECK (auto_cancel_unpaid_days BETWEEN 1 AND 3650),
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
