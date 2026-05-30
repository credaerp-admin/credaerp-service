-- Phase 6 stock deduction contention simulation.
-- Run in a disposable local database/session. Do not run on production data.
-- Requires app.tenant_id to be set on the session.

BEGIN;

-- Replace IDs if these collide in a test database.
INSERT INTO item (id, name, current_stock, purchase_rate, mrp, tenant_id)
VALUES (990001, 'PHASE6 FAST MOVER', 2000, 10, 12, appsec.current_tenant_id())
ON CONFLICT (id) DO UPDATE
SET current_stock = 2000;

DELETE FROM item_batch WHERE tenant_id = appsec.current_tenant_id() AND item_id = 990001;

INSERT INTO item_batch (item_id, batch_no, expiry_date, quantity, purchase_rate, mrp, tenant_id, created_at)
VALUES
  (990001, 'P6-A', CURRENT_DATE + 30, 1000, 10, 12, appsec.current_tenant_id(), CURRENT_TIMESTAMP - INTERVAL '2 days'),
  (990001, 'P6-B', CURRENT_DATE + 60, 1000, 10, 12, appsec.current_tenant_id(), CURRENT_TIMESTAMP - INTERVAL '1 day');

COMMIT;

-- Session A/B/C... strict FIFO test:
BEGIN;
SET LOCAL lock_timeout = '750ms';
SET LOCAL statement_timeout = '10s';

SELECT id, quantity, batch_no, expiry_date
FROM item_batch
WHERE tenant_id = appsec.current_tenant_id()
  AND item_id = 990001
  AND quantity > 0
ORDER BY expiry_date ASC NULLS LAST, created_at ASC, id ASC
FOR UPDATE;

-- In each concurrent session, deduct a different amount from the first returned row.
UPDATE item_batch
SET quantity = quantity - 5
WHERE id = (
    SELECT id
    FROM item_batch
    WHERE tenant_id = appsec.current_tenant_id()
      AND item_id = 990001
      AND quantity >= 5
    ORDER BY expiry_date ASC NULLS LAST, created_at ASC, id ASC
    LIMIT 1
)
AND quantity >= 5;

COMMIT;

-- Session A/B/C... deterministic FEFO update test:
BEGIN;
SET LOCAL lock_timeout = '500ms';
SET LOCAL statement_timeout = '10s';

WITH candidate AS (
    SELECT id
    FROM item_batch
    WHERE tenant_id = appsec.current_tenant_id()
      AND item_id = 990001
      AND quantity > 0
    ORDER BY expiry_date ASC NULLS LAST, created_at ASC, id ASC
    FOR UPDATE
    LIMIT 1
)
UPDATE item_batch ib
SET quantity = ib.quantity - 5
FROM candidate c
WHERE ib.id = c.id
  AND ib.tenant_id = appsec.current_tenant_id()
  AND ib.quantity >= 5
RETURNING ib.id, ib.batch_no, ib.quantity;

COMMIT;

-- Observe lock waits while simulation runs.
SELECT now() - a.query_start AS age,
       a.pid,
       a.state,
       l.locktype,
       l.relation::regclass AS relation,
       l.page,
       l.tuple,
       l.granted,
       a.query
FROM pg_locks l
JOIN pg_stat_activity a ON a.pid = l.pid
WHERE a.query ILIKE '%item_batch%'
ORDER BY age DESC;

-- Final stock invariant: total batch quantity must equal item.current_stock if the
-- simulation also updates item.current_stock in the tested application path.
SELECT item_id, SUM(quantity) AS batch_stock
FROM item_batch
WHERE tenant_id = appsec.current_tenant_id() AND item_id = 990001
GROUP BY item_id;
