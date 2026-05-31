-- Clean up any existing duplicate day_closure records, keeping the one with the highest ID
DELETE FROM day_closure a USING day_closure b
WHERE a.tenant_id = b.tenant_id
  AND a.closure_date = b.closure_date
  AND a.id < b.id;

DROP INDEX IF EXISTS idx_day_closure_tenant_date;

CREATE UNIQUE INDEX IF NOT EXISTS uq_day_closure_tenant_date
    ON day_closure (tenant_id, closure_date);
