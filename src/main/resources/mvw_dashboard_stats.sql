-- Materialized View for Dashboard Analytics
-- This view aggregates heavy metrics that don't need real-time precision (e.g. total item counts, low stock)
-- to reduce the load on the main item and transaction tables.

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
    CURRENT_TIMESTAMP as last_refreshed
FROM (SELECT DISTINCT tenant_id FROM app_user) t
LEFT JOIN item_agg i ON t.tenant_id = i.tenant_id
LEFT JOIN customer_agg c ON t.tenant_id = c.tenant_id
LEFT JOIN vendor_agg v ON t.tenant_id = v.tenant_id
LEFT JOIN held_sale_agg h ON t.tenant_id = h.tenant_id
LEFT JOIN advance_order_agg ao ON t.tenant_id = ao.tenant_id;

-- Unique index required for REFRESH MATERIALIZED VIEW CONCURRENTLY
CREATE UNIQUE INDEX idx_mvw_dashboard_stats_tenant_id ON mvw_dashboard_stats (tenant_id);
