-- ─────────────────────────────────────────────────────────────────────────────
-- V97: Fix chk_sales_invoice_status to allow 'Partial Return'
--
-- Root cause: V38 constrained status to ('Active','Cancelled','Draft','Returned')
-- but SaleDAO.saveSaleReturn() sets status = 'Partial Return' for partial returns.
-- This migration drops and recreates the constraint to include 'Partial Return'.
-- ─────────────────────────────────────────────────────────────────────────────

ALTER TABLE sales_invoice DROP CONSTRAINT IF EXISTS chk_sales_invoice_status;

ALTER TABLE sales_invoice ADD CONSTRAINT chk_sales_invoice_status
    CHECK (status IN ('Active', 'Cancelled', 'Draft', 'Returned', 'Partial Return'));
