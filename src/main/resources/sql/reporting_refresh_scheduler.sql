-- Phase 4 reporting refresh scheduler SQL.
-- Run from pg_cron, pgAgent, system cron + psql, or the application scheduler.
-- Requires app.tenant_id to be set on the session.

-- Full refresh, cron-safe through advisory lock inside the function.
SELECT *
FROM fn_refresh_materialized_reporting_layer(TRUE);

-- Incremental GL balance refresh for queued months.
WITH pending AS (
    SELECT DISTINCT tenant_id, date_trunc('month', period_start)::date AS month_start
    FROM report_refresh_queue
    WHERE status = 'PENDING'
      AND period_start IS NOT NULL
)
SELECT tenant_id, month_start, fn_refresh_gl_account_balance_monthly(month_start) AS rows_refreshed
FROM pending
ORDER BY tenant_id, month_start;

-- Dashboard read path: callers should use this view/table family, not raw ledger aggregation.
SELECT *
FROM mvw_fast_dashboard
WHERE tenant_id = appsec.current_tenant_id();

-- Staleness check for monitoring.
SELECT
    report_name,
    refresh_status,
    last_full_refresh_at,
    last_incremental_refresh_at,
    last_requested_at,
    EXTRACT(EPOCH FROM (now() - COALESCE(last_full_refresh_at, last_requested_at, updated_at))) AS stale_seconds,
    last_error
FROM report_refresh_state
WHERE tenant_id = appsec.current_tenant_id()
ORDER BY report_name;
