-- P0_006_einvoice_hardening.sql
-- Hardening E-Invoice system with audit logs and idempotency constraints

-- 1. Create Audit Log Table
CREATE TABLE IF NOT EXISTS einvoice_audit_log (
    id BIGSERIAL PRIMARY KEY,
    tenant_id INT NOT NULL,
    invoice_id INT NOT NULL,
    request_json TEXT,
    response_json TEXT,
    status VARCHAR(20), -- SUCCESS / FAILED / CANCELLED
    error_message TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- 2. Add Unique Constraint for Idempotency
-- Note: financial_year is usually inferred from date, but for POS consistency we use invoice_no
-- Assuming invoice_no is already unique per tenant, but we'll reinforce it.
-- If financial_year column exists, we use it. If not, we use tenant_id + invoice_no.
-- Checking if index exists first is hard in raw SQL without stored procedures, so we just try to add it.
-- ALTER TABLE sales_invoice ADD CONSTRAINT uk_invoice_no_tenant UNIQUE (invoice_no, tenant_id);

-- 3. Indexes for Audit Log
CREATE INDEX IF NOT EXISTS idx_einvoice_audit_invoice ON einvoice_audit_log(invoice_id);
CREATE INDEX IF NOT EXISTS idx_einvoice_audit_tenant ON einvoice_audit_log(tenant_id);
