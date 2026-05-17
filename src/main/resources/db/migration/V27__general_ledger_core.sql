-- Double-entry general ledger (Tally-style chart + vouchers + lines)

CREATE TABLE IF NOT EXISTS gl_account (
    id              SERIAL PRIMARY KEY,
    tenant_id       INTEGER NOT NULL DEFAULT 1,
    code            VARCHAR(30) NOT NULL,
    name            VARCHAR(200) NOT NULL,
    account_type    VARCHAR(20) NOT NULL,
    parent_id       INTEGER REFERENCES gl_account(id),
    is_active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_gl_account_tenant_code UNIQUE (tenant_id, code)
);

CREATE INDEX IF NOT EXISTS idx_gl_account_tenant_type ON gl_account(tenant_id, account_type);

CREATE TABLE IF NOT EXISTS gl_voucher (
    id              SERIAL PRIMARY KEY,
    tenant_id       INTEGER NOT NULL DEFAULT 1,
    voucher_date    DATE NOT NULL,
    voucher_type    VARCHAR(30) NOT NULL DEFAULT 'JOURNAL',
    narration       VARCHAR(500),
    source_module   VARCHAR(40) NOT NULL,
    source_id       INTEGER NOT NULL,
    reference_no    VARCHAR(100),
    status          VARCHAR(20) NOT NULL DEFAULT 'POSTED',
    created_by      INTEGER REFERENCES app_user(id),
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_gl_voucher_source UNIQUE (tenant_id, source_module, source_id)
);

CREATE INDEX IF NOT EXISTS idx_gl_voucher_tenant_date ON gl_voucher(tenant_id, voucher_date DESC);

CREATE TABLE IF NOT EXISTS gl_voucher_line (
    id              SERIAL PRIMARY KEY,
    tenant_id       INTEGER NOT NULL DEFAULT 1,
    voucher_id      INTEGER NOT NULL REFERENCES gl_voucher(id) ON DELETE CASCADE,
    line_no         INTEGER NOT NULL,
    account_id      INTEGER NOT NULL REFERENCES gl_account(id),
    debit           NUMERIC(18, 4) NOT NULL DEFAULT 0,
    credit          NUMERIC(18, 4) NOT NULL DEFAULT 0,
    notes           VARCHAR(300),
    CONSTRAINT chk_gl_voucher_line_debit_credit CHECK (
        (debit > 0 AND credit = 0) OR (credit > 0 AND debit = 0)
    )
);

CREATE INDEX IF NOT EXISTS idx_gl_voucher_line_voucher ON gl_voucher_line(voucher_id);
CREATE INDEX IF NOT EXISTS idx_gl_voucher_line_account ON gl_voucher_line(tenant_id, account_id);

-- Default chart for tenant 1 (single-tenant deployments)
INSERT INTO gl_account (tenant_id, code, name, account_type) VALUES
    (1, 'CASH', 'Cash in Hand', 'ASSET'),
    (1, 'BANK', 'Bank / UPI / Digital Clearing', 'ASSET'),
    (1, 'AR_TRADE', 'Sundry Debtors — Trade', 'ASSET'),
    (1, 'AP_TRADE', 'Sundry Creditors — Trade', 'LIABILITY'),
    (1, 'SALES_DOM', 'Sales — Domestic', 'INCOME'),
    (1, 'PURCHASES', 'Purchases / Inventory Inward (Expense)', 'EXPENSE'),
    (1, 'GST_OUT_CGST', 'GST Output — CGST', 'LIABILITY'),
    (1, 'GST_OUT_SGST', 'GST Output — SGST', 'LIABILITY'),
    (1, 'GST_OUT_IGST', 'GST Output — IGST', 'LIABILITY'),
    (1, 'GST_IN_CGST', 'GST Input — CGST (ITC)', 'ASSET'),
    (1, 'GST_IN_SGST', 'GST Input — SGST (ITC)', 'ASSET'),
    (1, 'GST_IN_IGST', 'GST Input — IGST (ITC)', 'ASSET'),
    (1, 'ROUND_OFF', 'Round Off', 'INCOME'),
    (1, 'OTHER_PURCHASE_CHARGES', 'Other Purchase Charges', 'EXPENSE')
ON CONFLICT (tenant_id, code) DO NOTHING;
