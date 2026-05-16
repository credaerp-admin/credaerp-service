-- Cess on line items (ad valorem on taxable); item master optional cess % for defaults at POS

ALTER TABLE item ADD COLUMN IF NOT EXISTS cess_percent NUMERIC(9, 4) DEFAULT 0;

ALTER TABLE sales_item ADD COLUMN IF NOT EXISTS cess_amount NUMERIC(14, 4) DEFAULT 0;
ALTER TABLE sales_return_item ADD COLUMN IF NOT EXISTS cess_amount NUMERIC(14, 4) DEFAULT 0;
ALTER TABLE purchase_item ADD COLUMN IF NOT EXISTS cess_amount NUMERIC(14, 4) DEFAULT 0;
ALTER TABLE purchase_return_item ADD COLUMN IF NOT EXISTS cess_amount NUMERIC(14, 4) DEFAULT 0;

COMMENT ON COLUMN item.cess_percent IS 'Optional ad valorem cess % on taxable value (0 = none).';
COMMENT ON COLUMN sales_item.cess_amount IS 'Cess amount for line (included in net_amount / tax reporting when >0).';
