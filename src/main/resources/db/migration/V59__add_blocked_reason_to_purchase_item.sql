-- V59: Add missing blocked_reason column to purchase_item
-- The Java code (PurchaseDAO line ~199) inserts into purchase_item.blocked_reason,
-- but this column was never created by any prior migration.
-- The existing itc_blocked_reason column serves the invoice-level field;
-- blocked_reason is the per-line ITC block reason used by PurchaseItem.getBlockedReason().

ALTER TABLE purchase_item
    ADD COLUMN IF NOT EXISTS blocked_reason VARCHAR(200);

-- Back-fill from the existing itc_blocked_reason so historical rows are consistent
UPDATE purchase_item
SET    blocked_reason = itc_blocked_reason
WHERE  blocked_reason IS NULL
  AND  itc_blocked_reason IS NOT NULL;

COMMENT ON COLUMN purchase_item.blocked_reason IS
    'Per-line ITC block reason populated by GstComplianceService (e.g. Composition Scheme, Unregistered vendor). '
    'Invoice-level reason is stored in purchase_invoice.itc_blocked_reason.';
