-- Add gemini_api_key column to company_settings for optional free Gemini OCR Vision
ALTER TABLE company_settings ADD COLUMN IF NOT EXISTS gemini_api_key VARCHAR(256);
