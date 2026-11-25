-- H2 mirror of the MySQL V4 migration (see MigrationParityTest).
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS retry_of_job_id bigint;
CREATE INDEX IF NOT EXISTS idx_job_retry_of ON ingestion_jobs (retry_of_job_id);
CREATE INDEX IF NOT EXISTS idx_job_extends ON ingestion_jobs (extends_job_id);
