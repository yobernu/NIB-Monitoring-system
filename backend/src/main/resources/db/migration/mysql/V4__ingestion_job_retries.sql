-- =====================================================================================
-- V4 — operator retries of ingestion jobs: a retry is a new job that points at the job it retries.
-- Guarded (re-runnable). Rollback to a release before V4 needs no data change (the column is ignored).
-- =====================================================================================

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN retry_of_job_id bigint NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'retry_of_job_id');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'CREATE INDEX idx_job_retry_of ON ingestion_jobs (retry_of_job_id)', 'DO 0')
             FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND index_name = 'idx_job_retry_of');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'CREATE INDEX idx_job_extends ON ingestion_jobs (extends_job_id)', 'DO 0')
             FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND index_name = 'idx_job_extends');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
