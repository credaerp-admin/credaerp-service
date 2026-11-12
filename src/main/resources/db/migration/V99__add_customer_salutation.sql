-- V99: Add salutation column to customer table
ALTER TABLE customer ADD COLUMN IF NOT EXISTS salutation VARCHAR(20);
