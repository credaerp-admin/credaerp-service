-- V14__add_unit_uqc_column.sql
-- Fixes UnitDAO mismatch and enables GST UQC reporting

ALTER TABLE unit ADD COLUMN IF NOT EXISTS uqc_code VARCHAR(10);
ALTER TABLE unit DROP COLUMN IF EXISTS short_name;

-- Ensure default units are present if they were missing due to previous SQL errors
-- Note: UnitDAO.ensureDefaultUnits() will also be called on next app startup
