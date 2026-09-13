-- Disable loyalty program by default
ALTER TABLE company_settings ALTER COLUMN loyalty_enabled SET DEFAULT false;

-- Disable for existing tenants (they can manually enable it)
UPDATE company_settings SET loyalty_enabled = false;
