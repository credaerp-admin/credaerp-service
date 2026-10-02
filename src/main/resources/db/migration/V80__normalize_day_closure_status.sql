-- Day closure has only two valid states. Older schema versions used mixed-case
-- 'Closed', which bypassed uppercase comparisons in the application and
-- produced finalized rows with incomplete zero summaries.
-- Tenant binding is enforced by a BEFORE UPDATE trigger. Flyway runs before
-- application login, so establish the context separately for every tenant
-- represented in the table before normalizing its rows.
DO $$
DECLARE
    tenant_context_id INTEGER;
BEGIN
    FOR tenant_context_id IN
        SELECT DISTINCT dc.tenant_id
        FROM day_closure dc
        WHERE dc.tenant_id IS NOT NULL
    LOOP
        PERFORM set_config('app.tenant_id', tenant_context_id::TEXT, true);

        UPDATE day_closure AS dc
        SET status = UPPER(TRIM(dc.status))
        WHERE dc.tenant_id = tenant_context_id
          AND dc.status IS NOT NULL;
    END LOOP;
END $$;

ALTER TABLE day_closure
    ALTER COLUMN status SET DEFAULT 'CLOSED';

ALTER TABLE day_closure
    DROP CONSTRAINT IF EXISTS day_closure_status_check;

ALTER TABLE day_closure
    ADD CONSTRAINT day_closure_status_check
    CHECK (status IN ('OPEN', 'CLOSED'));
