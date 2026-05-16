-- V24: Vendor Ledger and Precision Hardening

-- 0. Drop dependent views to allow column alteration
DROP VIEW IF EXISTS v_sales_profit;
DROP MATERIALIZED VIEW IF EXISTS mvw_dashboard_stats;

-- 1. Increase precision for rate columns to prevent rounding drift
ALTER TABLE purchase_item ALTER COLUMN purchase_rate TYPE NUMERIC(18,4);
ALTER TABLE purchase_item ALTER COLUMN taxable_value TYPE NUMERIC(18,4);

-- Add landed_cost if missing from purchase_item (transient in Java, should be persistent for audit)
DO $$ 
BEGIN
    IF NOT EXISTS (SELECT FROM pg_attribute WHERE attrelid = 'purchase_item'::regclass AND attname = 'landed_cost') THEN
        ALTER TABLE purchase_item ADD COLUMN landed_cost NUMERIC(18,4) DEFAULT 0;
    ELSE
        ALTER TABLE purchase_item ALTER COLUMN landed_cost TYPE NUMERIC(18,4);
    END IF;
END $$;

-- purchase_return_item uses 'rate'
ALTER TABLE purchase_return_item ALTER COLUMN rate TYPE NUMERIC(18,4);
ALTER TABLE purchase_return_item ALTER COLUMN taxable_value TYPE NUMERIC(18,4);

-- item_batch uses 'purchase_rate'
ALTER TABLE item_batch ALTER COLUMN purchase_rate TYPE NUMERIC(18,4);

ALTER TABLE sales_item ALTER COLUMN purchase_rate TYPE NUMERIC(18,4);

-- 2. Create Vendor Ledger for transactional SSOT
DO $$ 
BEGIN
    IF NOT EXISTS (SELECT FROM pg_tables WHERE schemaname = 'public' AND tablename = 'vendor_ledger') THEN
        CREATE TABLE vendor_ledger (
            id SERIAL PRIMARY KEY,
            tenant_id INTEGER NOT NULL,
            vendor_id INTEGER NOT NULL REFERENCES vendor(id),
            transaction_date DATE NOT NULL,
            transaction_type VARCHAR(50) NOT NULL, -- PURCHASE, PURCHASE_RETURN, PAYMENT, ADJUSTMENT, OPENING_BALANCE
            reference_id INTEGER, -- ID of purchase_invoice, purchase_return, or vendor_payment
            reference_no VARCHAR(100),
            debit_amount NUMERIC(18,2) DEFAULT 0, -- Decreases payable (Payments, Returns)
            credit_amount NUMERIC(18,2) DEFAULT 0, -- Increases payable (Purchases)
            running_balance NUMERIC(18,2) DEFAULT 0,
            notes TEXT,
            created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
            created_by INTEGER
        );

        CREATE INDEX idx_vendor_ledger_vendor ON vendor_ledger(tenant_id, vendor_id, transaction_date);
        CREATE INDEX idx_vendor_ledger_ref ON vendor_ledger(tenant_id, transaction_type, reference_id);
    END IF;
END $$;

-- 3. Add index to optimize outstanding calculations
CREATE INDEX IF NOT EXISTS idx_purchase_invoice_vendor_balance ON purchase_invoice(tenant_id, vendor_id, balance_amount) WHERE balance_amount != 0;

-- 4. Recreate dependent views
CREATE VIEW v_sales_profit AS
  SELECT si.invoice_no,
     si.invoice_date,
     s_item.item_id,
     s_item.quantity,
     s_item.rate AS selling_price,
     s_item.purchase_rate,
     (s_item.net_amount - (s_item.purchase_rate * (s_item.quantity)::numeric)) AS gross_profit
    FROM (sales_invoice si
      JOIN sales_item s_item ON ((si.id = s_item.sales_id)));

CREATE MATERIALIZED VIEW mvw_dashboard_stats AS
WITH
item_agg AS (SELECT tenant_id, COUNT(*) as total_items, SUM(CASE WHEN current_stock <= reorder_level THEN 1 ELSE 0 END) as low_stock_items FROM item WHERE is_active = true GROUP BY tenant_id),
customer_agg AS (SELECT tenant_id, COUNT(*) as total_customers FROM customer GROUP BY tenant_id),
vendor_agg AS (SELECT tenant_id, COUNT(*) as total_vendors FROM vendor WHERE is_active = true GROUP BY tenant_id),
held_sale_agg AS (SELECT tenant_id, COUNT(*) as held_sales_count, SUM(total_amount) as held_sales_value FROM held_sale GROUP BY tenant_id),
advance_order_agg AS (SELECT tenant_id, COUNT(*) FILTER (WHERE status = 'ACTIVE') as advance_orders_active, COUNT(*) FILTER (WHERE status = 'READY') as advance_orders_ready FROM advance_order GROUP BY tenant_id),
top_selling_ranked AS (
    SELECT tenant_id, item_id, SUM(qty) as net_qty, RANK() OVER (PARTITION BY tenant_id ORDER BY SUM(qty) DESC) as rnk
    FROM (
        SELECT si.tenant_id, si.item_id, si.quantity as qty FROM sales_item si JOIN sales_invoice sinv ON si.sales_id = sinv.id AND si.tenant_id = sinv.tenant_id WHERE sinv.invoice_date >= (CURRENT_DATE - INTERVAL '30 days') AND (sinv.status IS NULL OR sinv.status != 'Cancelled')
        UNION ALL
        SELECT sri.tenant_id, sri.item_id, -sri.quantity as qty FROM sales_return_item sri JOIN sales_return sr ON sri.return_id = sr.id AND sri.tenant_id = sr.tenant_id WHERE sr.return_date >= (CURRENT_DATE - INTERVAL '30 days')
    ) q GROUP BY tenant_id, item_id
),
top_selling AS (
    SELECT tsr.tenant_id, jsonb_object_agg(i.name, tsr.net_qty) as top_items_json
    FROM top_selling_ranked tsr JOIN item i ON tsr.item_id = i.id AND tsr.tenant_id = i.tenant_id WHERE tsr.rnk <= 10 GROUP BY tsr.tenant_id
),
doctor_stats AS (
    SELECT tenant_id, jsonb_object_agg(doctor_name, count) as doctor_stats_json
    FROM (SELECT tenant_id, doctor_name, COUNT(*) as count, RANK() OVER (PARTITION BY tenant_id ORDER BY COUNT(*) DESC) as rnk FROM sales_invoice WHERE doctor_name IS NOT NULL AND doctor_name != '' AND invoice_date >= (CURRENT_DATE - INTERVAL '30 days') AND (status IS NULL OR status != 'Cancelled') GROUP BY tenant_id, doctor_name) d WHERE d.rnk <= 10 GROUP BY tenant_id
),
monthly_trends AS (
    SELECT tenant_id, jsonb_object_agg(month_name, total) as monthly_sales_json
    FROM (SELECT tenant_id, TO_CHAR(dt, 'Mon YY') as month_name, SUM(amount) as total FROM (SELECT tenant_id, DATE_TRUNC('month', invoice_date) as dt, net_amount as amount FROM sales_invoice WHERE invoice_date >= (DATE_TRUNC('month', CURRENT_DATE) - INTERVAL '12 months') AND (status IS NULL OR status != 'Cancelled') UNION ALL SELECT tenant_id, DATE_TRUNC('month', return_date) as dt, -net_amount as amount FROM sales_return WHERE return_date >= (DATE_TRUNC('month', CURRENT_DATE) - INTERVAL '12 months')) m_base GROUP BY tenant_id, dt ORDER BY dt) m GROUP BY tenant_id
),
payment_modes AS (
    SELECT tenant_id, jsonb_object_agg(payment_mode, total) as payment_modes_json
    FROM (SELECT tenant_id, payment_mode, SUM(amount) as total FROM (SELECT tenant_id, COALESCE(payment_mode, 'Cash') as payment_mode, net_amount as amount FROM sales_invoice WHERE invoice_date >= (CURRENT_DATE - INTERVAL '30 days') AND (status IS NULL OR status != 'Cancelled') UNION ALL SELECT tenant_id, COALESCE(refund_mode, 'Cash') as payment_mode, -net_amount as amount FROM sales_return WHERE return_date >= (CURRENT_DATE - INTERVAL '30 days')) p_base GROUP BY tenant_id, payment_mode) p GROUP BY tenant_id
),
expiry_risk AS (
    SELECT ib.tenant_id, SUM(CASE WHEN ib.expiry_date < (CURRENT_DATE + INTERVAL '90 days') AND ib.quantity > 0 THEN ib.quantity * ib.purchase_rate ELSE 0 END) as risk_value, COUNT(DISTINCT CASE WHEN ib.expiry_date < CURRENT_DATE AND ib.quantity > 0 THEN ib.item_id END) AS expired_items, COUNT(DISTINCT CASE WHEN ib.expiry_date BETWEEN CURRENT_DATE AND (CURRENT_DATE + INTERVAL '90 days') AND ib.quantity > 0 THEN ib.item_id END) AS expiring_soon_items
    FROM item_batch ib GROUP BY ib.tenant_id
),
monthly_profit AS (
    SELECT tenant_id, SUM(profit) AS gross_profit FROM (
        SELECT si.tenant_id, (si.taxable_value - ((si.quantity * COALESCE(si.unit_ratio, 1) + COALESCE(si.loose_quantity, 0)) * COALESCE(si.purchase_rate, 0))) AS profit FROM sales_item si JOIN sales_invoice sinv ON si.sales_id = sinv.id AND si.tenant_id = sinv.tenant_id WHERE sinv.invoice_date >= DATE_TRUNC('month', CURRENT_DATE) AND (sinv.status IS NULL OR sinv.status != 'Cancelled')
        UNION ALL
        SELECT sri.tenant_id, -(sri.taxable_value - ((sri.quantity * COALESCE(si.unit_ratio, 1) + COALESCE(sri.loose_quantity, 0)) * COALESCE(si.purchase_rate, 0))) AS profit FROM sales_return_item sri JOIN sales_return sr ON sri.return_id = sr.id AND sri.tenant_id = sr.tenant_id JOIN sales_item si ON sri.sales_item_id = si.id AND sri.tenant_id = si.tenant_id WHERE sr.return_date >= DATE_TRUNC('month', CURRENT_DATE)
    ) p GROUP BY tenant_id
)
SELECT t.tenant_id, COALESCE(i.total_items, 0) as total_items, COALESCE(i.low_stock_items, 0) as low_stock_items, COALESCE(c.total_customers, 0) as total_customers, COALESCE(v.total_vendors, 0) as total_vendors, COALESCE(h.held_sales_count, 0) as held_sales_count, COALESCE(h.held_sales_value, 0) as held_sales_value, COALESCE(ao.advance_orders_active, 0) as advance_orders_active, COALESCE(ao.advance_orders_ready, 0) as advance_orders_ready, COALESCE(ts.top_items_json, '{}'::jsonb) as top_items_json, COALESCE(ds.doctor_stats_json, '{}'::jsonb) as doctor_stats_json, COALESCE(mt.monthly_sales_json, '{}'::jsonb) as monthly_sales_json, COALESCE(pm.payment_modes_json, '{}'::jsonb) as payment_modes_json, COALESCE(er.risk_value, 0) as expiry_risk_value, COALESCE(er.expired_items, 0) as expired_items, COALESCE(er.expiring_soon_items, 0) as expiring_soon_items, COALESCE(mp.gross_profit, 0) as gross_profit, CURRENT_TIMESTAMP as last_refreshed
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
LEFT JOIN monthly_profit mp ON t.tenant_id = mp.tenant_id;

CREATE UNIQUE INDEX IF NOT EXISTS idx_mvw_dashboard_stats_tenant_id ON mvw_dashboard_stats (tenant_id);
