-- V107: Quotations and Proforma Invoices module
CREATE TABLE IF NOT EXISTS quotation (
    id SERIAL PRIMARY KEY,
    quotation_no VARCHAR(50) NOT NULL,
    quotation_type VARCHAR(20) NOT NULL DEFAULT 'QUOTATION', -- 'QUOTATION' or 'PROFORMA'
    customer_id INT REFERENCES customer(id),
    customer_name VARCHAR(150),
    customer_phone VARCHAR(50),
    customer_address TEXT,
    customer_gstin VARCHAR(20),
    quotation_date TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    valid_until_date DATE,
    total_amount NUMERIC(18,4) NOT NULL DEFAULT 0,
    discount_amount NUMERIC(18,4) DEFAULT 0,
    taxable_amount NUMERIC(18,4) DEFAULT 0,
    cgst_amount NUMERIC(18,4) DEFAULT 0,
    sgst_amount NUMERIC(18,4) DEFAULT 0,
    igst_amount NUMERIC(18,4) DEFAULT 0,
    tax_amount NUMERIC(18,4) DEFAULT 0,
    net_amount NUMERIC(18,4) NOT NULL DEFAULT 0,
    status VARCHAR(20) DEFAULT 'ACTIVE', -- 'ACTIVE', 'CONVERTED', 'EXPIRED', 'CANCELLED'
    converted_sales_invoice_id INT,
    notes TEXT,
    created_by INT,
    tenant_id INT DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_quotation_tenant_no ON quotation (tenant_id, quotation_no);
CREATE INDEX IF NOT EXISTS idx_quotation_tenant_customer ON quotation (tenant_id, customer_id);
CREATE INDEX IF NOT EXISTS idx_quotation_tenant_date ON quotation (tenant_id, quotation_date DESC);
CREATE INDEX IF NOT EXISTS idx_quotation_tenant_status ON quotation (tenant_id, status);

CREATE TABLE IF NOT EXISTS quotation_item (
    id SERIAL PRIMARY KEY,
    quotation_id INT NOT NULL REFERENCES quotation(id) ON DELETE CASCADE,
    item_id INT NOT NULL REFERENCES item(id),
    variant_id INT REFERENCES item_variant(id),
    item_name VARCHAR(150) NOT NULL,
    barcode VARCHAR(100),
    sku VARCHAR(100),
    hsn_code VARCHAR(20),
    quantity INT NOT NULL DEFAULT 1,
    mrp NUMERIC(18,4) DEFAULT 0,
    rate NUMERIC(18,4) NOT NULL DEFAULT 0,
    discount_percent NUMERIC(5,2) DEFAULT 0,
    discount_amount NUMERIC(18,4) DEFAULT 0,
    taxable_value NUMERIC(18,4) DEFAULT 0,
    tax_percent NUMERIC(5,2) DEFAULT 0,
    cgst_amount NUMERIC(18,4) DEFAULT 0,
    sgst_amount NUMERIC(18,4) DEFAULT 0,
    igst_amount NUMERIC(18,4) DEFAULT 0,
    tax_amount NUMERIC(18,4) DEFAULT 0,
    net_amount NUMERIC(18,4) NOT NULL DEFAULT 0,
    tenant_id INT DEFAULT 1,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_quotation_item_quotation ON quotation_item (quotation_id);
