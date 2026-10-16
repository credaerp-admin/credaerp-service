-- Materialized View for Dashboard Analytics (v4)
-- OPTIMIZED: Removed correlated subquery in monthly_profit (was causing 47s refresh).
--            Replaced with a pre-aggregated JOIN.
--            Fixed top_selling LIMIT to use RANK() OVER PARTITION for multi-tenant correctness.

DROP MATERIALIZED VIEW IF EXISTS mvw_dashboard_stats;

CREATE MATERIALIZED VIEW mvw_dashboard_stats AS
WITH
item_agg AS (
    SELECT
        tenant_id,
        COUNT(*) as total_items,
        SUM(CASE WHEN current_stock <= reorder_level THEN 1 ELSE 0 END) as low_stock_items
    FROM item
    WHERE is_active = true
    GROUP BY tenant_id
),
customer_agg AS (
    SELECT tenant_id, COUNT(*) as total_customers FROM customer GROUP BY tenant_id
),
vendor_agg AS (
    SELECT tenant_id, COUNT(*) as total_vendors FROM vendor WHERE is_active = true GROUP BY tenant_id
),
held_sale_agg AS (
    SELECT
        tenant_id,
        COUNT(*) as held_sales_count,
        SUM(total_amount) as held_sales_value
    FROM held_sale
    GROUP BY tenant_id
),
advance_order_agg AS (
    SELECT
        tenant_id,
        COUNT(*) FILTER (WHERE status = 'ACTIVE') as advance_orders_active,
        COUNT(*) FILTER (WHERE status = 'READY') as advance_orders_ready
    FROM advance_order
    GROUP BY tenant_id
),
-- FIX H4: Use RANK() OVER PARTITION so each tenant gets its own top-10,
-- not a shared global top-10.
-- FIX: Top items now reflect NET quantity (sales minus returns)
top_selling_ranked AS (
    SELECT
        tenant_id,
        item_id,
        SUM(qty) as net_qty,
        RANK() OVER (PARTITION BY tenant_id ORDER BY SUM(qty) DESC) as rnk
    FROM (
        SELECT si.tenant_id, si.item_id, si.quantity as qty
        FROM sales_item si
        JOIN sales_invoice sinv ON si.sales_id = sinv.id AND si.tenant_id = sinv.tenant_id
        WHERE sinv.invoice_date >= (CURRENT_DATE - INTERVAL '30 days')
        AND (sinv.status IS NULL OR sinv.status != 'Cancelled')
        
        UNION ALL
        
        SELECT sri.tenant_id, sri.item_id, -sri.quantity as qty
        FROM sales_return_item sri
        JOIN sales_return sr ON sri.return_id = sr.id AND sri.tenant_id = sr.tenant_id
        WHERE sr.return_date >= (CURRENT_DATE - INTERVAL '30 days')
    ) q
    GROUP BY tenant_id, item_id
),
top_selling AS (
    SELECT
        tsr.tenant_id,
        jsonb_object_agg(i.name, tsr.net_qty) as top_items_json
    FROM top_selling_ranked tsr
    JOIN item i ON tsr.item_id = i.id AND tsr.tenant_id = i.tenant_id
    WHERE tsr.rnk <= 10
    GROUP BY tsr.tenant_id
),
doctor_stats AS (
    SELECT
        tenant_id,
        jsonb_object_agg(doctor_name, count) as doctor_stats_json
    FROM (
        SELECT tenant_id, doctor_name, COUNT(*) as count,
               RANK() OVER (PARTITION BY tenant_id ORDER BY COUNT(*) DESC) as rnk
        FROM sales_invoice
        WHERE doctor_name IS NOT NULL AND doctor_name != ''
        AND LOWER(TRIM(doctor_name)) != 'self'
        AND invoice_date >= (CURRENT_DATE - INTERVAL '30 days')
        AND (status IS NULL OR status != 'Cancelled')
        GROUP BY tenant_id, doctor_name
    ) d
    WHERE d.rnk <= 10
    GROUP BY tenant_id
),
-- FIX: Monthly trends now reflect NET revenue (sales minus returns)
monthly_trends AS (
    SELECT
        tenant_id,
        jsonb_object_agg(month_name, total) as monthly_sales_json
    FROM (
        SELECT
            tenant_id,
            TO_CHAR(dt, 'Mon YY') as month_name,
            SUM(amount) as total
        FROM (
            SELECT tenant_id, DATE_TRUNC('month', invoice_date) as dt, taxable_amount as amount
            FROM sales_invoice
            WHERE invoice_date >= (DATE_TRUNC('month', CURRENT_DATE) - INTERVAL '12 months')
            AND (status IS NULL OR status != 'Cancelled')
            
            UNION ALL
            
            SELECT tenant_id, DATE_TRUNC('month', return_date) as dt, -total_amount as amount
            FROM sales_return
            WHERE return_date >= (DATE_TRUNC('month', CURRENT_DATE) - INTERVAL '12 months')
        ) m_base
        GROUP BY tenant_id, dt
        ORDER BY dt
    ) m
    GROUP BY tenant_id
),
-- FIX: Payment modes reflect actual tender collection. Credit-note redemption
-- and customer credit are settlement instruments, not cash collected.
payment_modes AS (
    SELECT
        tenant_id,
        jsonb_object_agg(payment_mode, total) as payment_modes_json
    FROM (
        SELECT tenant_id, payment_mode, SUM(amount) as total
        FROM (
            SELECT si.tenant_id, COALESCE(sip.payment_mode, 'Cash') as payment_mode, sip.amount
            FROM sales_invoice_payment sip
            JOIN sales_invoice si ON si.id = sip.sales_invoice_id AND si.tenant_id = sip.tenant_id
            WHERE si.invoice_date >= (CURRENT_DATE - INTERVAL '30 days')
              AND (si.status IS NULL OR si.status != 'Cancelled')
              AND UPPER(REPLACE(COALESCE(sip.payment_mode, 'Cash'), ' ', '_')) NOT IN ('CREDIT', 'CREDIT_NOTE', 'ADVANCE', 'ADVANCE_ORDER')

            UNION ALL

            -- Legacy invoices may not have payment-line rows.
            SELECT si.tenant_id, COALESCE(si.payment_mode, 'Cash') as payment_mode, si.net_amount
            FROM sales_invoice si
            WHERE si.invoice_date >= (CURRENT_DATE - INTERVAL '30 days')
              AND (si.status IS NULL OR si.status != 'Cancelled')
              AND UPPER(REPLACE(COALESCE(si.payment_mode, 'Cash'), ' ', '_')) NOT IN ('CREDIT', 'CREDIT_NOTE', 'ADVANCE', 'ADVANCE_ORDER')
              AND NOT EXISTS (
                  SELECT 1 FROM sales_invoice_payment sip
                  WHERE sip.sales_invoice_id = si.id AND sip.tenant_id = si.tenant_id
              )

            UNION ALL

            SELECT tenant_id, COALESCE(payment_mode, 'Cash') as payment_mode, advance_amount_paid as amount
            FROM advance_order
            WHERE created_at >= (CURRENT_DATE - INTERVAL '30 days')
              AND advance_amount_paid > 0

            UNION ALL

            SELECT tenant_id, COALESCE(refund_mode, 'Cash') as payment_mode, -amount as amount
            FROM advance_order_refund
            WHERE refund_date >= (CURRENT_DATE - INTERVAL '30 days')
              AND amount > 0

            UNION ALL

            -- A credit note does not return money to the till/card account.
            SELECT tenant_id, COALESCE(refund_mode, 'Cash') as payment_mode, -refund_amount as amount
            FROM sales_return
            WHERE return_date >= (CURRENT_DATE - INTERVAL '30 days')
              AND UPPER(COALESCE(refund_mode, 'Cash')) NOT IN ('CREDIT_NOTE', 'CREDIT')
              AND refund_amount > 0

            UNION ALL

            -- FIX: Customer credit receipts — cash/UPI/card collected AFTER the sale
            -- (e.g. customer pays their outstanding credit balance 2 days later).
            -- These are real cash inflows and must appear in the payment mode split.
            SELECT cp.tenant_id, COALESCE(cp.payment_mode, 'Cash') as payment_mode, cp.amount
            FROM customer_payment cp
            WHERE cp.payment_date >= (CURRENT_DATE - INTERVAL '30 days')
              AND UPPER(COALESCE(cp.payment_mode, 'Cash')) NOT IN ('CREDIT', 'CREDIT_NOTE')

        ) p_base
        GROUP BY tenant_id, payment_mode
    ) p
    GROUP BY tenant_id
),
expiry_risk AS (
    SELECT
        ib.tenant_id,
        SUM(CASE WHEN ib.expiry_date <= (CURRENT_DATE + INTERVAL '90 days') AND ib.quantity > 0
            THEN (ib.quantity::numeric / NULLIF(
                CASE
                    WHEN i.pack_size IS NOT NULL AND i.pack_size > 1 THEN i.pack_size
                    WHEN i.ratio IS NOT NULL AND i.ratio > 1 THEN i.ratio
                    WHEN i.net_content ~* '^\s*[0-9]+(?:\.[0-9]+)?\s*$'
                      THEN (substring(i.net_content from '[0-9]+(?:\.[0-9]+)?'))::numeric
                    WHEN i.net_content ~* '(?i)[0-9]+\s*[xX*]\s*([0-9]+(?:\.[0-9]+)?)'
                      THEN (substring(i.net_content from '(?i)[0-9]+\s*[xX*]\s*([0-9]+(?:\.[0-9]+)?)'))::numeric
                    WHEN i.net_content ~* '(?i)(?:strip of\s+)?([0-9]+(?:\.[0-9]+)?)\s*(?:tab|cap|pill|pc|tablet|capsule|strip|''s)'
                      THEN (substring(i.net_content from '(?i)(?:strip of\s+)?([0-9]+(?:\.[0-9]+)?)\s*(?:tab|cap|pill|pc|tablet|capsule|strip|''s)'))::numeric
                    WHEN i.net_content ~* '^[0-9]+(?:\.[0-9]+)?' AND i.net_content ~* '(?i)(tab|cap|pill|strip|pc)'
                      THEN (substring(i.net_content from '^[0-9]+(?:\.[0-9]+)?'))::numeric
                    ELSE 1.0
                END, 0)) * COALESCE(NULLIF(ib.purchase_rate, 0), NULLIF(i.purchase_rate, 0), ib.mrp, i.mrp, 0)
            ELSE 0 END) as risk_value,
        COUNT(DISTINCT CASE WHEN ib.expiry_date < CURRENT_DATE AND ib.quantity > 0 THEN ib.item_id END) AS expired_items,
        COUNT(DISTINCT CASE WHEN ib.expiry_date BETWEEN CURRENT_DATE AND (CURRENT_DATE + INTERVAL '90 days')
              AND ib.quantity > 0 THEN ib.item_id END) AS expiring_soon_items
    FROM item_batch ib
    JOIN item i ON ib.item_id = i.id AND ib.tenant_id = i.tenant_id
    GROUP BY ib.tenant_id
),
-- FIX C4: Replace correlated subquery with a pre-aggregated JOIN.
-- OLD: triggered N×subquery (one per invoice row) — caused 47-second MV refresh.
-- NEW: single grouped JOIN over sales_item, then joined once to sales_invoice.
item_cost_agg AS (
    SELECT
        si.sales_id,
        si.tenant_id,
        SUM(
            COALESCE(si.purchase_rate, 0) *
            ((si.quantity * COALESCE(si.unit_ratio, 1) + COALESCE(si.loose_quantity, 0))::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0))
        ) AS total_cost
    FROM sales_item si
    GROUP BY si.sales_id, si.tenant_id
),
monthly_profit AS (
    SELECT
        tenant_id,
        SUM(profit) AS gross_profit
    FROM (
        -- Sales Profit (Positive)
        SELECT
            si.tenant_id,
            (si.taxable_value - (((si.quantity * COALESCE(si.unit_ratio, 1) + COALESCE(si.loose_quantity, 0))::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0)) * COALESCE(si.purchase_rate, 0))) AS profit
        FROM sales_item si
        JOIN sales_invoice sinv ON si.sales_id = sinv.id AND si.tenant_id = sinv.tenant_id
        WHERE sinv.invoice_date >= DATE_TRUNC('month', CURRENT_DATE)
        AND (sinv.status IS NULL OR sinv.status != 'Cancelled')

        UNION ALL

        -- Return Loss (Negative Profit)
        -- We join with original sales_item to ensure we use the correct original purchase_rate and unit_ratio
        SELECT
            sri.tenant_id,
            -(sri.taxable_value - (((sri.quantity * COALESCE(si.unit_ratio, 1) + COALESCE(sri.loose_quantity, 0))::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0)) * COALESCE(si.purchase_rate, 0))) AS profit
        FROM sales_return_item sri
        JOIN sales_return sr ON sri.return_id = sr.id AND sri.tenant_id = sr.tenant_id
        JOIN sales_item si ON sri.sales_item_id = si.id AND sri.tenant_id = si.tenant_id
        WHERE sr.return_date >= DATE_TRUNC('month', CURRENT_DATE)
    ) p
    GROUP BY tenant_id
),
sales_period_totals AS (
    SELECT
        tenant_id,
        COALESCE(SUM(CASE WHEN txn_date >= CURRENT_DATE THEN amount_taxable ELSE 0 END), 0) AS today_sale,
        COALESCE(SUM(CASE WHEN txn_date >= CURRENT_DATE THEN amount_net ELSE 0 END), 0) AS today_sale_net,
        COALESCE(SUM(CASE WHEN txn_date >= DATE_TRUNC('month', CURRENT_DATE)::date THEN amount_taxable ELSE 0 END), 0) AS month_sale,
        COALESCE(SUM(CASE WHEN txn_date >= DATE_TRUNC('month', CURRENT_DATE)::date THEN amount_net ELSE 0 END), 0) AS month_sale_net
    FROM (
        SELECT tenant_id, invoice_date::date AS txn_date, taxable_amount AS amount_taxable, net_amount AS amount_net
        FROM sales_invoice
        WHERE invoice_date >= DATE_TRUNC('month', CURRENT_DATE)
          AND UPPER(COALESCE(status, '')) NOT IN ('CANCELLED', 'VOID')
        UNION ALL
        SELECT tenant_id, return_date::date AS txn_date, -total_amount AS amount_taxable, -total_amount AS amount_net
        FROM sales_return
        WHERE return_date >= DATE_TRUNC('month', CURRENT_DATE)
    ) spt
    GROUP BY tenant_id
),
purchase_period_totals AS (
    SELECT
        tenant_id,
        COALESCE(SUM(CASE WHEN txn_date >= CURRENT_DATE THEN amount ELSE 0 END), 0) AS today_purchase,
        COALESCE(SUM(CASE WHEN txn_date >= DATE_TRUNC('month', CURRENT_DATE)::date THEN amount ELSE 0 END), 0) AS month_purchase
    FROM (
        SELECT tenant_id, invoice_date::date AS txn_date, net_amount AS amount
        FROM purchase_invoice
        WHERE invoice_date >= DATE_TRUNC('month', CURRENT_DATE)::date
        UNION ALL
        SELECT tenant_id, return_date::date AS txn_date, -net_amount AS amount
        FROM purchase_return
        WHERE return_date >= DATE_TRUNC('month', CURRENT_DATE)
          AND COALESCE(financial_impact_applied, false) = true
    ) ppt
    GROUP BY tenant_id
)
SELECT
    t.tenant_id,
    COALESCE(i.total_items, 0) as total_items,
    COALESCE(i.low_stock_items, 0) as low_stock_items,
    COALESCE(c.total_customers, 0) as total_customers,
    COALESCE(v.total_vendors, 0) as total_vendors,
    COALESCE(h.held_sales_count, 0) as held_sales_count,
    COALESCE(h.held_sales_value, 0) as held_sales_value,
    COALESCE(ao.advance_orders_active, 0) as advance_orders_active,
    COALESCE(ao.advance_orders_ready, 0) as advance_orders_ready,
    COALESCE(ts.top_items_json, '{}'::jsonb) as top_items_json,
    COALESCE(ds.doctor_stats_json, '{}'::jsonb) as doctor_stats_json,
    COALESCE(mt.monthly_sales_json, '{}'::jsonb) as monthly_sales_json,
    COALESCE(pm.payment_modes_json, '{}'::jsonb) as payment_modes_json,
    COALESCE(er.risk_value, 0) as expiry_risk_value,
    COALESCE(er.expired_items, 0) as expired_items,
    COALESCE(er.expiring_soon_items, 0) as expiring_soon_items,
    COALESCE(mp.gross_profit, 0) as gross_profit,
    GREATEST(COALESCE(spt.today_sale, 0), 0) AS today_sale,
    GREATEST(COALESCE(spt.today_sale_net, 0), 0) AS today_sale_net,
    GREATEST(COALESCE(spt.month_sale, 0), 0) AS month_sale,
    GREATEST(COALESCE(spt.month_sale_net, 0), 0) AS month_sale_net,
    GREATEST(COALESCE(ppt.today_purchase, 0), 0) AS today_purchase,
    GREATEST(COALESCE(ppt.month_purchase, 0), 0) AS month_purchase,
    CURRENT_TIMESTAMP as last_refreshed
FROM (SELECT DISTINCT tenant_id FROM app_user) t
LEFT JOIN item_agg i ON t.tenant_id = i.tenant_id
LEFT JOIN customer_agg c ON t.tenant_id = c.tenant_id
LEFT JOIN vendor_agg v ON t.tenant_id = v.tenant_id
LEFT JOIN held_sale_agg h ON t.tenant_id = h.tenant_id
LEFT JOIN advance_order_agg ao ON t.tenant_id = ao.tenant_id
LEFT JOIN top_selling ts ON t.tenant_id = ts.tenant_id
LEFT JOIN doctor_stats ds ON t.tenant_id = ds.tenant_id
LEFT JOIN monthly_trends mt ON t.tenant_id = mt.tenant_id
LEFT JOIN payment_modes pm ON t.tenant_id = pm.tenant_id
LEFT JOIN expiry_risk er ON t.tenant_id = er.tenant_id
LEFT JOIN monthly_profit mp ON t.tenant_id = mp.tenant_id
LEFT JOIN sales_period_totals spt ON t.tenant_id = spt.tenant_id
LEFT JOIN purchase_period_totals ppt ON t.tenant_id = ppt.tenant_id;

-- Unique index required for REFRESH MATERIALIZED VIEW CONCURRENTLY
CREATE UNIQUE INDEX idx_mvw_dashboard_stats_tenant_id ON mvw_dashboard_stats (tenant_id);
