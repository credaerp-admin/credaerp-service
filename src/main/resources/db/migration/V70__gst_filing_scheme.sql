-- V70: GST Filing Scheme Compliance (Indian GST Rules)
-- Adds filing scheme classification and annual turnover to drive period selector in GST Filing module
-- Schemes: MONTHLY (>₹5Cr), QRMP (≤₹5Cr, quarterly return + monthly payment), COMPOSITION (≤₹1.5Cr)

ALTER TABLE company_settings
    ADD COLUMN IF NOT EXISTS gst_filing_scheme VARCHAR(20) DEFAULT 'MONTHLY',
    ADD COLUMN IF NOT EXISTS annual_aggregate_turnover DECIMAL(14,2) DEFAULT 0;

COMMENT ON COLUMN company_settings.gst_filing_scheme IS
    'GST filing scheme: MONTHLY (turnover >5Cr), QRMP (≤5Cr, GSTR-1 quarterly + monthly PMT-06), COMPOSITION (≤1.5Cr, CMP-08 quarterly)';

COMMENT ON COLUMN company_settings.annual_aggregate_turnover IS
    'Previous financial year aggregate turnover in INR — used to determine eligible filing scheme';
