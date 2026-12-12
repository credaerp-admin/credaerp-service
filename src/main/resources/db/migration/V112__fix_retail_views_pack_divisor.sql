-- ============================================================
-- V112 — Pack/Sub-Unit Divisor Fix in Retail Analytics Views
-- Ensures weight/length items (KGS/LTR = 1000, MTR = 100) stored in
-- base sub-units divide stock and sales quantities by pack_size/ratio
-- so valuation and seasonal profit metrics are accurate (never 1000x inflated).
-- ============================================================

DROP VIEW IF EXISTS v_wholesale_retail_sales_summary;

CREATE VIEW v_wholesale_retail_sales_summary AS
SELECT
    si.tenant_id,
    si.invoice_date::date                                    AS sale_date,

    CASE
        WHEN UPPER(COALESCE(c.customer_type, 'RETAIL')) IN ('WHOLESALE', 'B2B', 'DISTRIBUTOR')
            THEN 'WHOLESALE'
        ELSE 'RETAIL'
    END                                                      AS channel,

    COUNT(DISTINCT si.id)                                    AS invoice_count,
    SUM(COALESCE(si.total_amount, 0))                        AS gross_revenue,
    SUM(COALESCE(si.discount_amount, 0))                     AS total_discount,
    SUM(COALESCE(si.taxable_amount, 0))                      AS taxable_revenue,
    SUM(COALESCE(si.tax_amount, 0))                          AS total_gst,
    SUM(COALESCE(si.net_amount, 0))                          AS net_revenue,
    SUM(COALESCE(si_agg.total_items, 0))                     AS total_items_sold,
    COUNT(DISTINCT si.customer_id)                           AS unique_customers
FROM sales_invoice si
LEFT JOIN customer c
       ON c.id = si.customer_id AND c.tenant_id = si.tenant_id
LEFT JOIN (
    SELECT
        sales_id,
        tenant_id,
        SUM(
            (COALESCE(quantity, 0) * COALESCE(NULLIF(unit_ratio, 0), 1) + COALESCE(loose_quantity, 0))::numeric
            / COALESCE(NULLIF(unit_ratio, 0), 1)
        ) AS total_items
    FROM sales_item
    GROUP BY sales_id, tenant_id
) si_agg
       ON si_agg.sales_id = si.id AND si_agg.tenant_id = si.tenant_id
WHERE UPPER(COALESCE(si.status, 'ACTIVE')) NOT IN ('CANCELLED', 'DRAFT')
GROUP BY
    si.tenant_id,
    si.invoice_date::date,
    CASE
        WHEN UPPER(COALESCE(c.customer_type, 'RETAIL')) IN ('WHOLESALE', 'B2B', 'DISTRIBUTOR')
            THEN 'WHOLESALE'
        ELSE 'RETAIL'
    END;

DROP VIEW IF EXISTS v_seasonal_category_report;

CREATE VIEW v_seasonal_category_report AS
SELECT
    si.tenant_id,
    DATE_TRUNC('month', si.invoice_date)::date               AS month_start,
    TO_CHAR(si.invoice_date, 'Mon YYYY')                     AS month_label,
    EXTRACT(YEAR  FROM si.invoice_date)::int                 AS sale_year,
    EXTRACT(MONTH FROM si.invoice_date)::int                 AS sale_month,

    COALESCE(cat.name, 'Uncategorized')                      AS category,
    COALESCE(br.name,  'General')                            AS sub_category,

    COUNT(DISTINCT si.id)                                    AS invoice_count,
    SUM(
        (COALESCE(sii.quantity, 0) * COALESCE(NULLIF(sii.unit_ratio, 0), NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1)
         + COALESCE(sii.loose_quantity, 0))::numeric
        / COALESCE(NULLIF(sii.unit_ratio, 0), NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1)
    )                                                        AS units_sold,
    SUM(COALESCE(sii.net_amount, 0))                         AS net_revenue,
    SUM(
        COALESCE(sii.net_amount, 0)
        - (
            (
                (COALESCE(sii.quantity, 0) * COALESCE(NULLIF(sii.unit_ratio, 0), NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1)
                 + COALESCE(sii.loose_quantity, 0))::numeric
                / COALESCE(NULLIF(sii.unit_ratio, 0), NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1)
            ) * COALESCE(NULLIF(sii.purchase_rate, 0), i.purchase_rate, 0)
        )
    )                                                        AS gross_profit,
    CASE
        WHEN SUM(COALESCE(sii.net_amount, 0)) > 0
        THEN ROUND(
            (
                SUM(
                    COALESCE(sii.net_amount, 0)
                    - (
                        (
                            (COALESCE(sii.quantity, 0) * COALESCE(NULLIF(sii.unit_ratio, 0), NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1)
                             + COALESCE(sii.loose_quantity, 0))::numeric
                            / COALESCE(NULLIF(sii.unit_ratio, 0), NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1)
                        ) * COALESCE(NULLIF(sii.purchase_rate, 0), i.purchase_rate, 0)
                    )
                ) / SUM(COALESCE(sii.net_amount, 0))
            ) * 100,
            2
        )
        ELSE 0
    END                                                      AS margin_pct
FROM sales_invoice si
JOIN sales_item sii
     ON sii.sales_id = si.id AND sii.tenant_id = si.tenant_id
LEFT JOIN item i
       ON i.id = sii.item_id AND i.tenant_id = sii.tenant_id
LEFT JOIN category cat
       ON cat.id = i.category_id
LEFT JOIN brand br
       ON br.id = i.brand_id
WHERE UPPER(COALESCE(si.status, 'ACTIVE')) NOT IN ('CANCELLED', 'DRAFT')
GROUP BY
    si.tenant_id,
    DATE_TRUNC('month', si.invoice_date),
    TO_CHAR(si.invoice_date, 'Mon YYYY'),
    EXTRACT(YEAR  FROM si.invoice_date),
    EXTRACT(MONTH FROM si.invoice_date),
    COALESCE(cat.name, 'Uncategorized'),
    COALESCE(br.name,  'General');

DROP VIEW IF EXISTS v_category_stock_snapshot;

CREATE VIEW v_category_stock_snapshot AS
SELECT
    i.tenant_id,
    COALESCE(cat.name, 'Uncategorized')                      AS category,
    COALESCE(br.name,  'General')                            AS sub_category,
    COUNT(DISTINCT i.id)                                     AS sku_count,
    SUM(
        CASE
            WHEN iv_agg.item_id IS NOT NULL
                THEN iv_agg.variant_stock::numeric / COALESCE(NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1)
            ELSE COALESCE(i.current_stock, 0)::numeric / COALESCE(NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1)
        END
    )                                                        AS total_stock,
    SUM(
        CASE
            WHEN iv_agg.item_id IS NOT NULL
                THEN iv_agg.variant_mrp_value::numeric / COALESCE(NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1)
            ELSE (COALESCE(i.current_stock, 0)::numeric / COALESCE(NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1))
                 * COALESCE(NULLIF(i.selling_rate, 0), i.mrp, 0)
        END
    )                                                        AS stock_value_at_mrp,
    SUM(
        CASE
            WHEN iv_agg.item_id IS NOT NULL
                THEN iv_agg.variant_cost_value::numeric / COALESCE(NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1)
            ELSE (COALESCE(i.current_stock, 0)::numeric / COALESCE(NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1))
                 * COALESCE(i.purchase_rate, 0)
        END
    )                                                        AS stock_value_at_cost
FROM item i
LEFT JOIN category cat
       ON cat.id = i.category_id
LEFT JOIN brand br
       ON br.id = i.brand_id
LEFT JOIN (
    SELECT
        iv.item_id,
        iv.tenant_id,
        SUM(COALESCE(iv.current_stock, 0)) AS variant_stock,
        SUM(COALESCE(iv.current_stock, 0) * COALESCE(NULLIF(iv.selling_rate, 0), iv.mrp, 0)) AS variant_mrp_value,
        SUM(COALESCE(iv.current_stock, 0) * COALESCE(iv.purchase_rate, 0)) AS variant_cost_value
    FROM item_variant iv
    WHERE iv.is_active = true
    GROUP BY iv.item_id, iv.tenant_id
) iv_agg
       ON iv_agg.item_id = i.id AND iv_agg.tenant_id = i.tenant_id
WHERE i.is_active = true
GROUP BY
    i.tenant_id,
    COALESCE(cat.name, 'Uncategorized'),
    COALESCE(br.name,  'General');
