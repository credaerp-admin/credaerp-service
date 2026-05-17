-- Migration: V34__session_invalidation.sql
-- Description: Adds session_version to app_user table for security hardening (session invalidation on password reset)

ALTER TABLE app_user
ADD COLUMN session_version INT NOT NULL DEFAULT 1;

COMMENT ON COLUMN app_user.session_version IS 'Incremented on password change to invalidate active sessions';
