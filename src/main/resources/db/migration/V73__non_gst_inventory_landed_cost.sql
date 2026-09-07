-- Non-GST buyers cannot claim input tax credit. Their inventory cost is the
-- GST-inclusive purchase amount, including for batches entered before the
-- application-side landed-cost fix.

DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN
        SELECT tenant_id
        FROM company_settings
        WHERE COALESCE(is_gst_registered, true) = false
    LOOP
        -- Tenant-bound update triggers require this context for every tenant.
        PERFORM set_config('app.tenant_id', t_id::text, true);

        WITH latest_purchase_cost AS (
            SELECT DISTINCT ON (pi.batch_id)
                   pi.batch_id,
                   CASE
                       WHEN (COALESCE(pi.quantity, 0)
                             + COALESCE(pi.free_quantity, 0)
                             + COALESCE(pi.loose_quantity, 0)::numeric
                               / NULLIF(COALESCE(pi.unit_ratio, 1), 0)) > 0
                       THEN pi.net_amount /
                            (COALESCE(pi.quantity, 0)
                             + COALESCE(pi.free_quantity, 0)
                             + COALESCE(pi.loose_quantity, 0)::numeric
                               / NULLIF(COALESCE(pi.unit_ratio, 1), 0))
                       ELSE pi.purchase_rate
                   END AS inclusive_rate
            FROM purchase_item pi
            JOIN purchase_invoice p
              ON p.id = pi.purchase_id AND p.tenant_id = pi.tenant_id
            WHERE pi.tenant_id = t_id
            ORDER BY pi.batch_id, p.invoice_date DESC, pi.id DESC
        )
        UPDATE item_batch ib
        SET purchase_rate = lpc.inclusive_rate
        FROM latest_purchase_cost lpc
        WHERE ib.id = lpc.batch_id
          AND ib.tenant_id = t_id
          AND lpc.inclusive_rate > 0;

        UPDATE sales_item si
        SET purchase_rate = ib.purchase_rate
        FROM item_batch ib
        WHERE si.batch_id = ib.id
          AND si.tenant_id = t_id
          AND ib.tenant_id = t_id
          AND ib.purchase_rate > 0;
    END LOOP;
END $$ LANGUAGE plpgsql;
