INSERT INTO gl_account_template (code, name, account_type)
VALUES ('LOYALTY_REDEMPTION', 'Loyalty Redemption Expense', 'EXPENSE')
ON CONFLICT (code) DO UPDATE
SET name = EXCLUDED.name,
    account_type = EXCLUDED.account_type;

-- CredaERP is an offline single-till deployment; tenant 1 is the seeded
-- tenant used by the existing GL bootstrap migrations.
SELECT set_config('app.tenant_id', '1', true);
INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
VALUES (1, 'LOYALTY_REDEMPTION', 'Loyalty Redemption Expense', 'EXPENSE', TRUE)
ON CONFLICT (tenant_id, code) DO NOTHING;
