-- Parent item stock is the aggregate used by existing inventory screens;
-- variant stock is its optional breakdown. The parent may include unassigned
-- stock, but it must never be lower than the active variant total.
CREATE OR REPLACE VIEW v_variant_stock_reconciliation AS
SELECT
    i.tenant_id,
    i.id AS item_id,
    i.name AS item_name,
    i.current_stock AS parent_stock,
    COALESCE(SUM(CASE WHEN v.is_active THEN v.current_stock ELSE 0 END), 0) AS active_variant_stock,
    i.current_stock - COALESCE(SUM(CASE WHEN v.is_active THEN v.current_stock ELSE 0 END), 0) AS unallocated_stock,
    COUNT(v.id) FILTER (WHERE v.is_active) AS active_variant_count
FROM item i
LEFT JOIN item_variant v ON v.item_id = i.id AND v.tenant_id = i.tenant_id
WHERE EXISTS (
    SELECT 1 FROM item_variant vx
    WHERE vx.item_id = i.id AND vx.tenant_id = i.tenant_id AND vx.is_active
)
GROUP BY i.tenant_id, i.id, i.name, i.current_stock;

CREATE INDEX IF NOT EXISTS idx_item_variant_stock_reconciliation
    ON item_variant (tenant_id, item_id, is_active, current_stock);
