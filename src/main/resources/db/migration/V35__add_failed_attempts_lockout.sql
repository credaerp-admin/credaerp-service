-- Migration: V35__add_failed_attempts_lockout.sql
-- Description: Adds failed_attempts and locked_until columns to app_user table to support lockout policies.

ALTER TABLE app_user
ADD COLUMN IF NOT EXISTS failed_attempts INT NOT NULL DEFAULT 0,
ADD COLUMN IF NOT EXISTS locked_until TIMESTAMP;

COMMENT ON COLUMN app_user.failed_attempts IS 'Number of consecutive failed login attempts';
COMMENT ON COLUMN app_user.locked_until IS 'Timestamp until which the user account is locked';
