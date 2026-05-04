-- Migration: Add GSTR-3B performance indexes
-- Version: P0_010

CREATE INDEX IF NOT EXISTS idx_purchase_item_purchase_id ON purchase_item(purchase_id);
CREATE INDEX IF NOT EXISTS idx_gst_recon_purchase_id ON gst_reconciliation_result(purchase_invoice_id);
CREATE INDEX IF NOT EXISTS idx_gst_2b_import_inv_supp ON gst_2b_import(invoice_no, supplier_gstin);
