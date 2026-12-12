-- V106: Add garment specifications, customer credit terms, and eway bill support
ALTER TABLE item ADD COLUMN IF NOT EXISTS season VARCHAR(50);
ALTER TABLE item ADD COLUMN IF NOT EXISTS gsm VARCHAR(30);
ALTER TABLE item ADD COLUMN IF NOT EXISTS composition VARCHAR(150);

ALTER TABLE customer ADD COLUMN IF NOT EXISTS credit_period_days INT DEFAULT 0;
