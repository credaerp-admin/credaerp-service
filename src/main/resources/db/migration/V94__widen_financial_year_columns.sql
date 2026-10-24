-- =============================================================================
-- V94: Widen financial_year columns to VARCHAR(20)
-- Prevents character varying(10) overflow when financial year labels such as
-- 'FY 2025-2026' or formatted strings are stored or compared.
-- =============================================================================

ALTER TABLE gst_filing_period ALTER COLUMN financial_year TYPE VARCHAR(20);
ALTER TABLE invoice_counter ALTER COLUMN financial_year TYPE VARCHAR(20);
