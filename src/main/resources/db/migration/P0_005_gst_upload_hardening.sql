-- Migration for GST Auto Upload Logging and Queueing
-- Tracks direct portal uploads via GSP APIs

CREATE TABLE IF NOT EXISTS gst_upload_log (
    id SERIAL PRIMARY KEY,
    tenant_id INTEGER NOT NULL DEFAULT 1,
    gstin TEXT NOT NULL,
    period TEXT NOT NULL, -- Format: MMYYYY
    type TEXT NOT NULL, -- GSTR1, GSTR3B
    status TEXT NOT NULL DEFAULT 'PENDING', -- PENDING, UPLOADED, PROCESSING, SUCCESS, FAILED
    reference_id TEXT, -- IRN or GSP reference
    error_json TEXT, -- Raw error details from GSTN
    retry_count INTEGER DEFAULT 0,
    last_retry_at TIMESTAMP,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_gst_upload_period ON gst_upload_log(period, tenant_id);
