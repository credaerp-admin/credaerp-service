-- V68: Widen VARCHAR columns in gst_return_snapshot_version that were too narrow.
-- Root cause: after a DB restore from an older backup, the old schema had VARCHAR(20)
-- for columns. If the user generates returns before restarting the app (which re-runs
-- Flyway migrations), the narrow column causes "value too long for VARCHAR(20)".
-- Widening to VARCHAR(50) is safe and idempotent.

ALTER TABLE gst_return_snapshot_version
    ALTER COLUMN gstin         TYPE VARCHAR(50),
    ALTER COLUMN filing_period TYPE VARCHAR(50),
    ALTER COLUMN return_type   TYPE VARCHAR(50);

-- Also widen older gst_return_snapshot table (from V3) for consistency.
DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name='gst_return_snapshot') THEN
    ALTER TABLE gst_return_snapshot
      ALTER COLUMN type   TYPE VARCHAR(50),
      ALTER COLUMN period TYPE VARCHAR(50),
      ALTER COLUMN status TYPE VARCHAR(30);
  END IF;
END $$;
