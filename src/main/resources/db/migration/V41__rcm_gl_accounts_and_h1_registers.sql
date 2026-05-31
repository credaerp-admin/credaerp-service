-- =============================================================================
-- V41: RCM GL Accounts
-- Remediation for CA Certification Blockers:
--   1. RCM twin-entry: GST liability (output) + ITC asset (input) on payment
-- =============================================================================

-- ─────────────────────────────────────────────────────────────────────────────
-- RCM GL ACCOUNTS
-- Under GST § 9(3)/(4), the buyer is liable to pay tax under Reverse Charge.
-- Two symmetric accounts are required per tax head:
--   a) RCM_OUT_* — Output tax liability (Dr: Purchases, Cr: RCM_OUT_*)
--   b) RCM_ITC_* — Input tax asset claimable AFTER payment (Dr: RCM_ITC_*, Cr: RCM_OUT_*)
-- ─────────────────────────────────────────────────────────────────────────────
INSERT INTO gl_account (tenant_id, code, name, account_type) VALUES
    (1, 'RCM_OUT_CGST', 'RCM Output Tax Payable — CGST',   'LIABILITY'),
    (1, 'RCM_OUT_SGST', 'RCM Output Tax Payable — SGST',   'LIABILITY'),
    (1, 'RCM_OUT_IGST', 'RCM Output Tax Payable — IGST',   'LIABILITY'),
    (1, 'RCM_OUT_CESS', 'RCM Output Tax Payable — Cess',   'LIABILITY'),
    (1, 'RCM_ITC_CGST', 'RCM Input Tax Credit — CGST',     'ASSET'),
    (1, 'RCM_ITC_SGST', 'RCM Input Tax Credit — SGST',     'ASSET'),
    (1, 'RCM_ITC_IGST', 'RCM Input Tax Credit — IGST',     'ASSET'),
    (1, 'RCM_ITC_CESS', 'RCM Input Tax Credit — Cess',     'ASSET')
ON CONFLICT (tenant_id, code) DO NOTHING;
