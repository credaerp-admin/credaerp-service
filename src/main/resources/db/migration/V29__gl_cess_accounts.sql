INSERT INTO gl_account (tenant_id, code, name, account_type) VALUES
    (1, 'GST_OUT_CESS', 'GST Output — Cess', 'LIABILITY'),
    (1, 'GST_IN_CESS', 'GST Input — Cess (ITC)', 'ASSET')
ON CONFLICT (tenant_id, code) DO NOTHING;
