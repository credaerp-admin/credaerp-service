-- Alter supply_nature column length to 100 to support formatted document counts (e.g. 'Total X | Cancelled Y') in the DOC summary section.
ALTER TABLE gstr1_materialized_cache ALTER COLUMN supply_nature TYPE VARCHAR(100);
