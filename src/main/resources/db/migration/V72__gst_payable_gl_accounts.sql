-- =============================================================================
-- V72: Add GST Payable accounts to General Ledger
-- =============================================================================

INSERT INTO gl_account_template (code, name, account_type) VALUES
    ('GST_PAYABLE_CGST', 'GST Payable - CGST', 'LIABILITY'),
    ('GST_PAYABLE_SGST', 'GST Payable - SGST', 'LIABILITY'),
    ('GST_PAYABLE_IGST', 'GST Payable - IGST', 'LIABILITY'),
    ('GST_PAYABLE_CESS', 'GST Payable - Cess', 'LIABILITY')
ON CONFLICT (code) DO NOTHING;

DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM gl_account WHERE tenant_id IS NOT NULL
    LOOP
        -- Bypass RLS/Tenant trigger by setting the context to the current tenant
        PERFORM set_config('app.tenant_id', t_id::text, true);

        INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
        VALUES (t_id, 'GST_PAYABLE_CGST', 'GST Payable - CGST', 'LIABILITY', TRUE)
        ON CONFLICT (tenant_id, code) DO NOTHING;

        INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
        VALUES (t_id, 'GST_PAYABLE_SGST', 'GST Payable - SGST', 'LIABILITY', TRUE)
        ON CONFLICT (tenant_id, code) DO NOTHING;

        INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
        VALUES (t_id, 'GST_PAYABLE_IGST', 'GST Payable - IGST', 'LIABILITY', TRUE)
        ON CONFLICT (tenant_id, code) DO NOTHING;

        INSERT INTO gl_account (tenant_id, code, name, account_type, is_active)
        VALUES (t_id, 'GST_PAYABLE_CESS', 'GST Payable - Cess', 'LIABILITY', TRUE)
        ON CONFLICT (tenant_id, code) DO NOTHING;
    END LOOP;
END;
$$ LANGUAGE plpgsql;
