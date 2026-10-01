-- V78: Mobile Scanner Companion — session tracking and remote scan audit log
-- These are purely additive tables. No existing tables are modified.

CREATE TABLE IF NOT EXISTS scanner_sessions (
    id           SERIAL PRIMARY KEY,
    device_id    VARCHAR(64)  NOT NULL,
    device_name  VARCHAR(128),
    paired_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    last_seen_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    is_active    BOOLEAN      NOT NULL DEFAULT TRUE
);

CREATE INDEX IF NOT EXISTS idx_scanner_sessions_device ON scanner_sessions(device_id);

COMMENT ON TABLE scanner_sessions IS 'Tracks mobile barcode scanner devices paired to this POS terminal.';

CREATE TABLE IF NOT EXISTS remote_scan_log (
    id         SERIAL PRIMARY KEY,
    device_id  VARCHAR(64)  NOT NULL,
    barcode    VARCHAR(64)  NOT NULL,
    item_id    INTEGER,
    item_name  VARCHAR(256),
    quantity   INTEGER      NOT NULL DEFAULT 1,
    resolved   BOOLEAN      NOT NULL DEFAULT FALSE,
    scanned_at TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_remote_scan_log_date   ON remote_scan_log(scanned_at);

COMMENT ON TABLE remote_scan_log IS 'Audit trail of every barcode scanned from a paired mobile device.';
