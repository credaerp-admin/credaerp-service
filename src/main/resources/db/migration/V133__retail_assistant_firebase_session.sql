-- Stores only the Firebase refresh token for the current local tenant.
-- The token is encrypted by the desktop application before it reaches this table;
-- the Firebase password is never stored.
CREATE TABLE IF NOT EXISTS retail_assistant_firebase_session (
    tenant_id INTEGER PRIMARY KEY,
    firebase_email VARCHAR(320) NOT NULL,
    encrypted_refresh_token TEXT NOT NULL,
    cloud_tenant_key UUID NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_retail_assistant_firebase_session_store
    ON retail_assistant_firebase_session (cloud_tenant_key);
