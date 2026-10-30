-- V96__fix_advance_order_pack_size_totals.sql
-- Fix estimated_total_amount in advance_order where pack MRP was previously multiplied directly by unit quantity
-- instead of accounting for item pack size (ratio).

DO $$
DECLARE
    t_id INTEGER;
BEGIN
    FOR t_id IN SELECT DISTINCT tenant_id FROM advance_order WHERE tenant_id IS NOT NULL
    LOOP
        PERFORM set_config('app.tenant_id', t_id::text, true);

        UPDATE advance_order ao
        SET estimated_total_amount = sub.calc_total
        FROM (
            SELECT aoi.advance_order_id,
                   ROUND(SUM(
                       COALESCE(aoi.unit_mrp, 0) * (aoi.quantity / GREATEST(COALESCE(i.ratio, 1), COALESCE(i.pack_size, 1), 1))
                   ), 2) AS calc_total
            FROM advance_order_item aoi
            JOIN item i ON aoi.item_id = i.id
            WHERE aoi.tenant_id = t_id
            GROUP BY aoi.advance_order_id
        ) sub
        WHERE ao.id = sub.advance_order_id
          AND ao.tenant_id = t_id
          AND ao.status NOT IN ('CANCELLED', 'EXPIRED', 'CONVERTED');
    END LOOP;
END;
$$ LANGUAGE plpgsql;
