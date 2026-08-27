SELECT ao.id, ao.order_no, ao.customer_name, ao.advance_amount_paid, SUM(aoi.reserved_quantity) as blocked_qty
FROM advance_order ao
JOIN advance_order_item aoi ON ao.id = aoi.advance_order_id
WHERE aoi.item_id = 1 AND aoi.reserved_quantity > 0 AND ao.status NOT IN ('CANCELLED','EXPIRED','CONVERTED')
GROUP BY ao.id, ao.order_no, ao.customer_name, ao.advance_amount_paid;
