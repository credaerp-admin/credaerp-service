-- Speeds up stale OPEN shift lookup: WHERE closure_date < CURRENT_DATE AND status = 'OPEN' AND tenant_id = ?
CREATE INDEX IF NOT EXISTS idx_day_closure_tenant_open_date
    ON day_closure (tenant_id, closure_date)
    WHERE status = 'OPEN';
