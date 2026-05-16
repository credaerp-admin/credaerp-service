-- Migration to support multi-terminal operations and cash denomination tracking in Day Closure.
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS terminal_id VARCHAR(50);
ALTER TABLE day_closure ADD COLUMN IF NOT EXISTS denomination_json JSONB;

-- Index for multi-terminal support
CREATE INDEX IF NOT EXISTS idx_dc_terminal ON day_closure(terminal_id);
