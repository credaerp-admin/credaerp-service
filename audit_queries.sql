-- Sales data
SELECT sinv.invoice_no, sinv.invoice_date, c.gst_no AS customer_gstin, 
       si.item_name, si.hsn_code, si.tax_percent, 
       si.taxable_value, si.tax_amount, si.net_amount, si.cgst_amount, si.sgst_amount, si.igst_amount
FROM sales_item si
JOIN sales_invoice sinv ON si.sales_id = sinv.id
LEFT JOIN customer c ON sinv.customer_id = c.id;

-- Purchase data
SELECT pi.invoice_no, pi.invoice_date, v.gst_no AS vendor_gstin, 
       pii.item_name, pii.hsn_code, pii.tax_percent, 
       pii.purchase_rate, pii.tax_amount, pii.net_amount
FROM purchase_item pii
JOIN purchase_invoice pi ON pii.purchase_id = pi.id
LEFT JOIN vendor v ON pi.vendor_id = v.id;

-- Invalid GSTINs in customers
SELECT id, name, gst_no FROM customer WHERE gst_no IS NOT NULL AND gst_no <> '' AND length(gst_no) <> 15;

-- Invalid GSTINs in vendors
SELECT id, name, gst_no FROM vendor WHERE gst_no IS NOT NULL AND gst_no <> '' AND length(gst_no) <> 15;

-- Missing HSN in item master
SELECT id, name, hsn_code FROM item WHERE hsn_code IS NULL OR hsn_code = '';
