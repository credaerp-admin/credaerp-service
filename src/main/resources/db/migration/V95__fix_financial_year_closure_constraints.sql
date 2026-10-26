-- V95__fix_financial_year_closure_constraints.sql
-- Fix unique constraints on financial_year_closure:
-- 1. Drop the legacy unique constraint on (closure_date, tenant_id). Closure operations should
--    not be limited to one per calendar day, nor should reopening and re-closing on the same date fail.
ALTER TABLE financial_year_closure DROP CONSTRAINT IF EXISTS financial_year_closure_closure_date_tenant_id_key;
DROP INDEX IF EXISTS financial_year_closure_closure_date_tenant_id_key;

-- 2. Enforce unique active closure per financial year: only one CLOSED record per (tenant_id, fy_end_date).
CREATE UNIQUE INDEX IF NOT EXISTS uq_financial_year_closure_closed ON financial_year_closure (tenant_id, fy_end_date) WHERE status = 'CLOSED';
