ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS day_closure_enforced BOOLEAN DEFAULT FALSE;
