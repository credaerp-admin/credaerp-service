WITH SalesVelocity AS (
    SELECT 
        si.item_id, 
        SUM(si.quantity + (si.loose_quantity / NULLIF(si.unit_ratio, 0))) AS sold_qty_90d, 
        COUNT(DISTINCT s.id) AS bill_count_90d, 
        COUNT(DISTINCT s.invoice_date) AS selling_days_90d 
    FROM sales_item si 
    JOIN sales_invoice s ON si.sales_id = s.id 
    WHERE s.invoice_date >= CURRENT_DATE - INTERVAL '90' DAY 
    AND s.tenant_id = 1 
    GROUP BY si.item_id 
), 
CurrentStock AS (
    SELECT 
        i.id AS item_id, 
        i.name AS item_name, 
        i.net_content, 
        c.name AS category_name, 
        COALESCE(SUM(ib.quantity), 0) AS total_stock_packs, 
        COALESCE(SUM(ib.quantity * ib.purchase_rate), 0) AS total_stock_value, 
        MIN(ib.created_at) AS oldest_stock_date 
    FROM item i 
    LEFT JOIN item_batch ib ON i.id = ib.item_id 
    LEFT JOIN category c ON i.category_id = c.id 
    WHERE i.tenant_id = 1 
    GROUP BY i.id, i.name, i.net_content, c.name 
) 
SELECT 
    cs.*, 
    COALESCE(sv.sold_qty_90d, 0) AS sold_qty, 
    COALESCE(sv.bill_count_90d, 0) AS bill_count, 
    COALESCE(sv.selling_days_90d, 0) AS selling_days, 
    CASE WHEN COALESCE(sv.selling_days_90d, 0) > 0 THEN ROUND(COALESCE(sv.sold_qty_90d, 0) / sv.selling_days_90d, 2) ELSE 0 END AS velocity, 
    CASE 
        WHEN COALESCE(sv.bill_count_90d, 0) >= 10 THEN 'FAST MOVING' 
        WHEN COALESCE(sv.bill_count_90d, 0) BETWEEN 1 AND 9 THEN 'SLOW MOVING' 
        ELSE 'NON-MOVING' 
    END AS movement_type, 
    CASE 
        WHEN COALESCE(sv.bill_count_90d, 0) = 0 AND cs.total_stock_value > 5000 THEN 'CASH DRAIN' 
        WHEN cs.total_stock_packs > (COALESCE(sv.sold_qty_90d, 0) * 2) AND sv.sold_qty_90d > 0 THEN 'OVERSTOCKED' 
        ELSE 'HEALTHY' 
    END AS status_flag 
FROM CurrentStock cs 
LEFT JOIN SalesVelocity sv ON cs.item_id = sv.item_id 
ORDER BY cs.total_stock_value DESC;
