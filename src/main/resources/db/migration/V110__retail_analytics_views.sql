-- ============================================================
-- V110 — Retail Analytics Views (Phase 7)
-- Provides three reporting views for the CLOTHING / Retail verticals:
--   1. v_wholesale_retail_sales_summary  — daily sales split by customer type
--   2. v_seasonal_category_report        — monthly category/brand sales for season analysis
--   3. v_category_stock_snapshot         — current stock-on-hand by category & brand
-- All views use verified base schema columns (sales_invoice, sales_item, item, category, brand, item_variant).
-- ============================================================

-- ── View 1: Wholesale vs Retail daily summary ───────────────────────────────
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
    SELECT sales_id, tenant_id, SUM(quantity) AS total_items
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

-- ── View 2: Seasonal category sales report ───────────────────────────────────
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
    SUM(COALESCE(sii.quantity, 0))                           AS units_sold,
    SUM(COALESCE(sii.net_amount, 0))                         AS net_revenue,
    SUM(
        COALESCE(sii.net_amount, 0)
        - (COALESCE(sii.quantity, 0) * COALESCE(NULLIF(sii.purchase_rate, 0), i.purchase_rate, 0))
    )                                                        AS gross_profit,
    CASE
        WHEN SUM(COALESCE(sii.net_amount, 0)) > 0
        THEN ROUND(
            (
                SUM(
                    COALESCE(sii.net_amount, 0)
                    - (COALESCE(sii.quantity, 0) * COALESCE(NULLIF(sii.purchase_rate, 0), i.purchase_rate, 0))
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

-- ── View 3: Stock-on-hand by category (variant-aware) ────────────────────────
DROP VIEW IF EXISTS v_category_stock_snapshot;

CREATE VIEW v_category_stock_snapshot AS
SELECT
    i.tenant_id,
    COALESCE(cat.name, 'Uncategorized')                      AS category,
    COALESCE(br.name,  'General')                            AS sub_category,
    COUNT(DISTINCT i.id)                                     AS sku_count,
    SUM(
        CASE
            WHEN iv_agg.item_id IS NOT NULL THEN iv_agg.variant_stock
            ELSE COALESCE(i.current_stock, 0)
        END
    )                                                        AS total_stock,
    SUM(
        CASE
            WHEN iv_agg.item_id IS NOT NULL THEN iv_agg.variant_mrp_value
            ELSE COALESCE(i.current_stock, 0) * COALESCE(NULLIF(i.selling_rate, 0), i.mrp, 0)
        END
    )                                                        AS stock_value_at_mrp,
    SUM(
        CASE
            WHEN iv_agg.item_id IS NOT NULL THEN iv_agg.variant_cost_value
            ELSE COALESCE(i.current_stock, 0) * COALESCE(i.purchase_rate, 0)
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

COMMENT ON VIEW v_wholesale_retail_sales_summary IS
    'Phase 7: Daily Wholesale vs Retail sales split. Used by ReportsController "Sales by Channel" report.';
COMMENT ON VIEW v_seasonal_category_report IS
    'Phase 7: Monthly category/brand sales aggregation. Used by ReportsController "Season Report".';
COMMENT ON VIEW v_category_stock_snapshot IS
    'Phase 7: Current stock-on-hand grouped by category/brand (variant-aware). Used for seasonal inventory analysis.';
