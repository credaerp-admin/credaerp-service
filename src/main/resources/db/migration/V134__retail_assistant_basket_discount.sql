-- Preserve the fixed whole-bill discount separately from per-line discounts.
-- The combined discount_amount remains the customer-facing total discount.
ALTER TABLE retail_assistant_bill
    ADD COLUMN IF NOT EXISTS basket_discount_amount NUMERIC(18,4) NOT NULL DEFAULT 0;
