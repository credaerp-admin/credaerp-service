-- Materialized View for Dashboard Analytics (v5)
-- FIXED: Added today_sale, today_purchase, month_sale, month_sale_net, month_purchase columns.
--        Fixed gross_profit to use taxable (ex-GST) sales value minus purchase cost —
--        industry standard: Gross Profit = Net Sales (ex-tax) - COGS.
--        Previously used net_amount (GST-inclusive) which inflated gross profit incorrectly.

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
top_selling_ranked AS (
    SELECT
        si.tenant_id,
        si.item_id,
        SUM(si.quantity) as qty,
        RANK() OVER (PARTITION BY si.tenant_id ORDER BY SUM(si.quantity) DESC) as rnk
    FROM sales_item si
    JOIN sales_invoice sinv ON si.sales_id = sinv.id AND si.tenant_id = sinv.tenant_id
    WHERE sinv.invoice_date >= (CURRENT_DATE - INTERVAL '30 days')
    AND (sinv.status IS NULL OR sinv.status != 'Cancelled')
    GROUP BY si.tenant_id, si.item_id
),
top_selling AS (
    SELECT
        tsr.tenant_id,
        jsonb_object_agg(i.name, tsr.qty) as top_items_json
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
        AND invoice_date >= (CURRENT_DATE - INTERVAL '30 days')
        AND (status IS NULL OR status != 'Cancelled')
        GROUP BY tenant_id, doctor_name
    ) d
    WHERE d.rnk <= 10
    GROUP BY tenant_id
),
monthly_trends AS (
    SELECT
        tenant_id,
        jsonb_object_agg(month_name, total) as monthly_sales_json
    FROM (
        SELECT
            tenant_id,
            TO_CHAR(DATE_TRUNC('month', invoice_date), 'Mon YY') as month_name,
            SUM(net_amount) as total
        FROM sales_invoice
        WHERE invoice_date >= (DATE_TRUNC('month', CURRENT_DATE) - INTERVAL '12 months')
        AND (status IS NULL OR status != 'Cancelled')
        GROUP BY tenant_id, DATE_TRUNC('month', invoice_date)
        ORDER BY DATE_TRUNC('month', invoice_date)
    ) m
    GROUP BY tenant_id
),
payment_modes AS (
    SELECT
        tenant_id,
        jsonb_object_agg(payment_mode, total) as payment_modes_json
    FROM (
        SELECT
            tenant_id,
            COALESCE(payment_mode, 'Cash') as payment_mode,
            SUM(net_amount) as total
        FROM sales_invoice
        WHERE invoice_date >= (CURRENT_DATE - INTERVAL '30 days')
        AND (status IS NULL OR status != 'Cancelled')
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
-- Pre-aggregated item cost per invoice (avoids N×correlated subquery)
item_cost_agg AS (
    SELECT
        si.sales_id,
        si.tenant_id,
        SUM(
            COALESCE(si.purchase_rate, 0) *
            (COALESCE(si.quantity, 0)::numeric + COALESCE(si.loose_quantity, 0)::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0))
        ) AS total_cost
    FROM sales_item si
    GROUP BY si.sales_id, si.tenant_id
),
-- FIXED: Gross Profit = Taxable Revenue (ex-GST) - Purchase Cost (ex-GST)
-- Industry standard: compare like-with-like. total_amount is the ex-tax subtotal on sales_invoice.
-- This ensures GST collected on behalf of govt is NOT counted as profit.
monthly_profit AS (
    SELECT
        sinv.tenant_id,
        SUM(sinv.total_amount - COALESCE(ica.total_cost, 0)) AS gross_profit
    FROM sales_invoice sinv
    LEFT JOIN item_cost_agg ica ON ica.sales_id = sinv.id AND ica.tenant_id = sinv.tenant_id
    WHERE sinv.invoice_date >= DATE_TRUNC('month', CURRENT_DATE)
    AND (sinv.status IS NULL OR sinv.status != 'Cancelled')
    GROUP BY sinv.tenant_id
),
-- Today's sale & purchase stats (real-time — refreshed with MV)
today_sale_agg AS (
    SELECT
        tenant_id,
        -- total_amount = taxable (ex-GST) — used for profit calculation display
        SUM(total_amount) AS today_sale,
        -- net_amount = GST-inclusive — what the customer actually paid
        SUM(net_amount)   AS today_sale_net
    FROM sales_invoice
    WHERE invoice_date = CURRENT_DATE
    AND (status IS NULL OR status != 'Cancelled')
    GROUP BY tenant_id
),
month_sale_agg AS (
    SELECT
        tenant_id,
        SUM(total_amount) AS month_sale,
        SUM(net_amount)   AS month_sale_net
    FROM sales_invoice
    WHERE invoice_date >= DATE_TRUNC('month', CURRENT_DATE)
    AND (status IS NULL OR status != 'Cancelled')
    GROUP BY tenant_id
),
today_purchase_agg AS (
    SELECT
        tenant_id,
        -- net_amount on purchase invoices is what was paid to vendor (GST-inclusive)
        SUM(net_amount) AS today_purchase
    FROM purchase_invoice
    WHERE invoice_date = CURRENT_DATE
    GROUP BY tenant_id
),
month_purchase_agg AS (
    SELECT
        tenant_id,
        SUM(net_amount) AS month_purchase
    FROM purchase_invoice
    WHERE invoice_date >= DATE_TRUNC('month', CURRENT_DATE)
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
    -- Today's real-time stats
    COALESCE(ts2.today_sale, 0)          as today_sale,
    COALESCE(ts2.today_sale_net, 0)      as today_sale_net,
    COALESCE(tp.today_purchase, 0)       as today_purchase,
    -- Month-to-date stats
    COALESCE(ms.month_sale, 0)           as month_sale,
    COALESCE(ms.month_sale_net, 0)       as month_sale_net,
    COALESCE(mp2.month_purchase, 0)      as month_purchase,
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
LEFT JOIN today_sale_agg ts2 ON t.tenant_id = ts2.tenant_id
LEFT JOIN today_purchase_agg tp ON t.tenant_id = tp.tenant_id
LEFT JOIN month_sale_agg ms ON t.tenant_id = ms.tenant_id
LEFT JOIN month_purchase_agg mp2 ON t.tenant_id = mp2.tenant_id;

-- Unique index required for REFRESH MATERIALIZED VIEW CONCURRENTLY
CREATE UNIQUE INDEX idx_mvw_dashboard_stats_tenant_id ON mvw_dashboard_stats (tenant_id);
