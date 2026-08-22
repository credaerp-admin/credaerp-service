-- Add remaining Gemini model configuration for company settings
ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS gemini_model VARCHAR(100);
