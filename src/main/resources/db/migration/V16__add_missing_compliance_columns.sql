-- Add is_registered to master tables for GST compliance tracking
ALTER TABLE vendor ADD COLUMN IF NOT EXISTS is_registered BOOLEAN DEFAULT FALSE;
ALTER TABLE customer ADD COLUMN IF NOT EXISTS is_registered BOOLEAN DEFAULT FALSE;

-- Update existing registered flags based on GSTIN presence
UPDATE vendor SET is_registered = TRUE WHERE COALESCE(gst_no, '') <> '';
UPDATE customer SET is_registered = TRUE WHERE COALESCE(gst_no, '') <> '';

-- Add missing tracking columns to gst_filing_period for GSTR-3B and ITC management
ALTER TABLE gst_filing_period ADD COLUMN IF NOT EXISTS status VARCHAR(50) DEFAULT 'OPEN';
ALTER TABLE gst_filing_period ADD COLUMN IF NOT EXISTS opening_itc_balance DECIMAL(15,2) DEFAULT 0;
ALTER TABLE gst_filing_period ADD COLUMN IF NOT EXISTS closing_itc_balance DECIMAL(15,2) DEFAULT 0;
ALTER TABLE gst_filing_period ADD COLUMN IF NOT EXISTS arn VARCHAR(100);
