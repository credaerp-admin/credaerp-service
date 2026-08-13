-- Drop the strict tenant_id, closure_date unique constraint which blocks multi-terminal day closures
DROP INDEX IF EXISTS uq_day_closure_tenant_date;

-- Replace with a constraint that accounts for the terminal (or shift), allowing multiple closures on the same date for different terminals
CREATE UNIQUE INDEX IF NOT EXISTS uq_day_closure_tenant_date_terminal
    ON day_closure (tenant_id, closure_date, COALESCE(terminal_id, 'MAIN'));
