SELECT vendor_id, vendor_name, txn_date, entry_type, reference_no, debit, credit, sort_order FROM (
SELECT v.id AS vendor_id, v.name AS vendor_name, pi.invoice_date::timestamp AS txn_date, 
  'Purchase Invoice' AS entry_type, pi.invoice_no AS reference_no, 
  COALESCE(pi.net_amount, 0) AS debit, 0::numeric AS credit, 1 AS sort_order 
FROM purchase_invoice pi 
JOIN vendor v ON pi.vendor_id = v.id AND v.tenant_id = pi.tenant_id 
WHERE pi.tenant_id = 1 
UNION ALL 
SELECT v.id AS vendor_id, v.name AS vendor_name, vp.payment_date::timestamp AS txn_date, 
  'Vendor Payment' AS entry_type, COALESCE(pi.invoice_no, CONCAT('VP-', vp.id)) AS reference_no, 
  0::numeric AS debit, COALESCE(vp.amount, 0) AS credit, 2 AS sort_order 
FROM vendor_payment vp 
JOIN vendor v ON vp.vendor_id = v.id AND v.tenant_id = vp.tenant_id 
LEFT JOIN purchase_invoice pi ON vp.purchase_invoice_id = pi.id AND pi.tenant_id = vp.tenant_id 
WHERE vp.tenant_id = 1 
UNION ALL 
SELECT v.id AS vendor_id, v.name AS vendor_name, pr.return_date AS txn_date, 
  'Purchase Return' AS entry_type, pr.return_no AS reference_no, 
  0::numeric AS debit, COALESCE(pr.net_amount, 0) AS credit, 3 AS sort_order 
FROM purchase_return pr 
JOIN vendor v ON pr.vendor_id = v.id AND v.tenant_id = pr.tenant_id 
WHERE pr.tenant_id = 1 
UNION ALL 
SELECT v.id AS vendor_id, v.name AS vendor_name, pi.invoice_date::timestamp AS txn_date, 
  'Purchase Payment' AS entry_type, pi.invoice_no AS reference_no, 
  0::numeric AS debit, COALESCE(pi.paid_amount, 0) AS credit, 4 AS sort_order 
FROM purchase_invoice pi 
JOIN vendor v ON pi.vendor_id = v.id AND v.tenant_id = pi.tenant_id 
WHERE COALESCE(pi.paid_amount, 0) > 0 
  AND pi.tenant_id = 1 
) ledger_txn ORDER BY vendor_name ASC, txn_date ASC, sort_order ASC, reference_no ASC;
