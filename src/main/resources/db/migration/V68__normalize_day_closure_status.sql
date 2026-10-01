-- Day closure has only two valid states. Older schema versions used mixed-case
-- 'Closed', which bypassed uppercase comparisons in the application and
-- produced finalized rows with incomplete zero summaries.
UPDATE day_closure
SET status = UPPER(TRIM(status))
WHERE status IS NOT NULL;

ALTER TABLE day_closure
    ALTER COLUMN status SET DEFAULT 'CLOSED';

ALTER TABLE day_closure
    DROP CONSTRAINT IF EXISTS day_closure_status_check;

ALTER TABLE day_closure
    ADD CONSTRAINT day_closure_status_check
    CHECK (status IN ('OPEN', 'CLOSED'));
