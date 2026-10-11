-- Persist print orientation independently of the operating-system printer default.
-- AUTO preserves existing behaviour while allowing A5/half-A4 invoices to be
-- forced to landscape on drivers that reuse a portrait default.
ALTER TABLE company_settings
    ADD COLUMN IF NOT EXISTS print_orientation VARCHAR(20) DEFAULT 'AUTO';

UPDATE company_settings
SET print_orientation = 'AUTO'
WHERE print_orientation IS NULL
   OR UPPER(TRIM(print_orientation)) NOT IN ('AUTO', 'LANDSCAPE', 'PORTRAIT');

ALTER TABLE company_settings
    ALTER COLUMN print_orientation SET DEFAULT 'AUTO',
    ALTER COLUMN print_orientation SET NOT NULL;
