-- Normalize sales_invoice status to CamelCase
UPDATE sales_invoice SET status = 'Active' WHERE UPPER(status) = 'ACTIVE';
UPDATE sales_invoice SET status = 'Cancelled' WHERE UPPER(status) = 'CANCELLED';
UPDATE sales_invoice SET status = 'Draft' WHERE UPPER(status) = 'DRAFT';
UPDATE sales_invoice SET status = 'Returned' WHERE UPPER(status) = 'RETURNED';

-- Normalize sales_item status as well if present
-- Actually sales_item doesn't have a status field based on schema, but just in case:
-- UPDATE sales_item SET status = 'Active' WHERE UPPER(status) = 'ACTIVE';
-- UPDATE sales_item SET status = 'Cancelled' WHERE UPPER(status) = 'CANCELLED';

-- Add Check constraint
ALTER TABLE sales_invoice 
ADD CONSTRAINT chk_sales_invoice_status 
CHECK (status IN ('Active', 'Cancelled', 'Draft', 'Returned'));
