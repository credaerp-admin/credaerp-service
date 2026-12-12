-- V118: Historical channel reports must use the invoice snapshot, not mutable
-- customer master data.
CREATE OR REPLACE VIEW v_wholesale_retail_sales_summary AS
SELECT
    si.tenant_id,
    si.invoice_date::date AS sale_date,
    CASE WHEN UPPER(COALESCE(si.sales_channel, 'RETAIL')) IN ('WHOLESALE', 'B2B', 'DISTRIBUTOR')
         THEN 'WHOLESALE' ELSE 'RETAIL' END AS channel,
    COUNT(DISTINCT si.id) AS invoice_count,
    SUM(COALESCE(si.total_amount, 0)) AS gross_revenue,
    SUM(COALESCE(si.discount_amount, 0)) AS total_discount,
    SUM(COALESCE(si.taxable_amount, 0)) AS taxable_revenue,
    SUM(COALESCE(si.tax_amount, 0)) AS total_gst,
    SUM(COALESCE(si.net_amount, 0)) AS net_revenue,
    SUM(COALESCE(si_agg.total_items, 0)) AS total_items_sold,
    COUNT(DISTINCT si.customer_id) AS unique_customers
FROM sales_invoice si
LEFT JOIN (
    SELECT sales_id, tenant_id,
           SUM((COALESCE(quantity, 0) * COALESCE(NULLIF(unit_ratio, 0), 1)
                + COALESCE(loose_quantity, 0))::numeric
               / COALESCE(NULLIF(unit_ratio, 0), 1)) AS total_items
    FROM sales_item
    GROUP BY sales_id, tenant_id
) si_agg ON si_agg.sales_id = si.id AND si_agg.tenant_id = si.tenant_id
WHERE UPPER(COALESCE(si.status, 'ACTIVE')) NOT IN ('CANCELLED', 'DRAFT')
GROUP BY si.tenant_id, si.invoice_date::date,
         CASE WHEN UPPER(COALESCE(si.sales_channel, 'RETAIL')) IN ('WHOLESALE', 'B2B', 'DISTRIBUTOR')
              THEN 'WHOLESALE' ELSE 'RETAIL' END;
