-- =============================================================================
-- V44: WAL Archiving Readiness Tracking and Sequence Alignment Auto-Fix
-- Adds database-level checks for continuous archiving (PITR dependency)
-- and procedural helpers to correct sequence drifts on system startup.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. wal_readiness_status
--    Tracks history of WAL archiving configuration assessments.
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS wal_readiness_status (
    id                  BIGSERIAL PRIMARY KEY,
    checked_at          TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    wal_level           VARCHAR(30) NOT NULL,
    archive_mode        VARCHAR(10) NOT NULL,
    archive_command     TEXT,
    is_ready            BOOLEAN NOT NULL,
    notes               TEXT,
    tenant_id           INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX IF NOT EXISTS idx_wal_readiness_checked
    ON wal_readiness_status (tenant_id, checked_at DESC);

COMMENT ON TABLE wal_readiness_status IS
    'Continuous tracking of WAL archiving and replica settings required for PITR.';

-- -----------------------------------------------------------------------------
-- 2. log_wal_readiness Function
--    Procedurally checks wal_level, archive_mode, and archive_command parameters
--    and logs the current assessment to the readiness status table.
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION log_wal_readiness()
RETURNS BOOLEAN AS $$
DECLARE
    w_level VARCHAR(30);
    a_mode VARCHAR(10);
    a_command TEXT;
    is_ok BOOLEAN;
BEGIN
    SHOW wal_level INTO w_level;
    SHOW archive_mode INTO a_mode;
    SHOW archive_command INTO a_command;
    
    is_ok := (a_mode = 'on' AND w_level IN ('replica', 'logical'));
    
    INSERT INTO wal_readiness_status (wal_level, archive_mode, archive_command, is_ready, notes)
    VALUES (w_level, a_mode, a_command, is_ok, 
            CASE WHEN is_ok THEN 'WAL archiving is configured correctly.'
                 ELSE 'CRITICAL: WAL archiving is disabled or wal_level is insufficient. PITR is not possible.'
            END);
            
    RETURN is_ok;
END;
$$ LANGUAGE plpgsql;

-- -----------------------------------------------------------------------------
-- 3. proc_align_all_sequences Function
--    Scans the database catalog for all active sequences linked to table columns,
--    checks if the sequence value has drifted behind the max ID in the table
--    (typical after database restores or manual interventions), and automatically
--    aligns them using setval() to prevent duplicate key collisions.
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION proc_align_all_sequences()
RETURNS TABLE(seq_name TEXT, old_val BIGINT, new_val BIGINT) AS $$
DECLARE
    r RECORD;
    max_id BIGINT;
    curr_val BIGINT;
BEGIN
    FOR r IN 
        SELECT 
            t.relname AS table_name,
            a.attname AS column_name,
            s.relname AS sequence_name
        FROM pg_class s
        JOIN pg_depend d ON d.objid = s.oid AND d.classid = 'pg_class'::regclass AND d.refclassid = 'pg_class'::regclass
        JOIN pg_class t ON t.oid = d.refobjid
        JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = d.refobjsubid
        WHERE s.relkind = 'S'
    LOOP
        -- Get current max id in the associated table
        BEGIN
            EXECUTE format('SELECT COALESCE(MAX(%I), 0) FROM %I', r.column_name, r.table_name) INTO max_id;
        EXCEPTION WHEN OTHERS THEN
            -- Skip tables that might not exist or be accessible in this context
            CONTINUE;
        END;
        
        -- Get last value of sequence
        BEGIN
            EXECUTE format('SELECT last_value FROM %I', r.sequence_name) INTO curr_val;
        EXCEPTION WHEN OTHERS THEN
            CONTINUE;
        END;
        
        -- Check and auto-fix drift
        IF curr_val < max_id THEN
            EXECUTE format('SELECT setval(%L, %s, true)', r.sequence_name, max_id);
            seq_name := r.sequence_name;
            old_val := curr_val;
            new_val := max_id;
            RETURN NEXT;
        END IF;
    END LOOP;
END;
$$ LANGUAGE plpgsql;
