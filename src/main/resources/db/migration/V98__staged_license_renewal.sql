-- Allow a replacement license to be entered while the current license is
-- still active. The pending key is promoted automatically after the current
-- expiry date, so the existing license remains authoritative until then.
ALTER TABLE license_info ADD COLUMN IF NOT EXISTS pending_license_key TEXT;
ALTER TABLE license_info ADD COLUMN IF NOT EXISTS pending_pharmacy_name VARCHAR(200);
ALTER TABLE license_info ADD COLUMN IF NOT EXISTS pending_activation_date DATE;
ALTER TABLE license_info ADD COLUMN IF NOT EXISTS pending_expiry_date DATE;
ALTER TABLE license_info ADD COLUMN IF NOT EXISTS pending_hardware_fingerprint VARCHAR(64);
ALTER TABLE license_info ADD COLUMN IF NOT EXISTS pending_license_type VARCHAR(20);
ALTER TABLE license_info ADD COLUMN IF NOT EXISTS pending_max_users INTEGER;
ALTER TABLE license_info ADD COLUMN IF NOT EXISTS pending_product_profile VARCHAR(30);
ALTER TABLE license_info ADD COLUMN IF NOT EXISTS pending_created_at TIMESTAMP;
