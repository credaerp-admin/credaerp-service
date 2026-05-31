-- =============================================================================
-- V52: Online banking-grade indexes
-- Standard index creation (non-concurrent) is safe for single-terminal POS deployment
-- and avoids Flyway-metadata transaction lock contention.
-- =============================================================================

CREATE INDEX IF NOT EXISTS idx_gl_voucher_line_tenant_voucher_account_cover
    ON gl_voucher_line (tenant_id, voucher_id, account_id)
    INCLUDE (debit, credit);

CREATE INDEX IF NOT EXISTS idx_audit_log_tenant_id_cover_hash
    ON audit_log (tenant_id, id)
    INCLUDE (previous_hash, current_hash, action, table_name, record_id, user_id);

CREATE INDEX IF NOT EXISTS idx_sales_item_tenant_sales_expiry
    ON sales_item (tenant_id, sales_id, expiry_date)
    WHERE expiry_date IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_inventory_ledger_tenant_item_batch_time_cover
    ON inventory_ledger (tenant_id, item_id, batch_id, created_at DESC)
    INCLUDE (quantity_change, unit_cost, total_value, reference_no);
