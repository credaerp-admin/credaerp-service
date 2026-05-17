-- V32: Add missing E-Invoice and E-Way Bill columns to sales_invoice
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS irn VARCHAR(100);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS ack_no VARCHAR(100);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS ack_date TIMESTAMP;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS signed_qr_code TEXT;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS transporter_id VARCHAR(50);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS transporter_name VARCHAR(100);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS vehicle_no VARCHAR(20);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS distance INT;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS exchange_linked_invoice_id INT;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS recipient_email VARCHAR(100);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS recipient_mobile VARCHAR(20);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS supply_date_time TIMESTAMP;
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS eway_bill_no VARCHAR(50);
ALTER TABLE sales_invoice ADD COLUMN IF NOT EXISTS transporter_gstin VARCHAR(20);
