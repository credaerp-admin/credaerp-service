CREATE TABLE IF NOT EXISTS owner_report_settings (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL UNIQUE DEFAULT 1,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    smtp_host VARCHAR(255),
    smtp_port INTEGER NOT NULL DEFAULT 587,
    smtp_username VARCHAR(320),
    smtp_password_ciphertext TEXT,
    smtp_from VARCHAR(320),
    recipient VARCHAR(2000),
    report_hour INTEGER NOT NULL DEFAULT 6,
    report_minute INTEGER NOT NULL DEFAULT 15,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_owner_report_settings_tenant ON owner_report_settings(tenant_id);
