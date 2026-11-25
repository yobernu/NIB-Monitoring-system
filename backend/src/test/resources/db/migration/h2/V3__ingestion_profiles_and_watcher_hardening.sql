-- H2 mirror of db/migration/mysql/V3__ingestion_profiles_and_watcher_hardening.sql (tests only).

ALTER TABLE servers ADD COLUMN IF NOT EXISTS pipeline_order integer;
ALTER TABLE servers ADD COLUMN IF NOT EXISTS terminal_hop boolean DEFAULT FALSE NOT NULL;
ALTER TABLE servers ADD COLUMN IF NOT EXISTS channel varchar(50);
ALTER TABLE servers ADD COLUMN IF NOT EXISTS file_name_patterns varchar(255);
ALTER TABLE servers ADD COLUMN IF NOT EXISTS time_zone varchar(64);
ALTER TABLE servers ADD COLUMN IF NOT EXISTS min_level varchar(10);
ALTER TABLE servers ADD COLUMN IF NOT EXISTS expected_interval_minutes integer;
ALTER TABLE servers ADD COLUMN IF NOT EXISTS last_file_received_at timestamp(6);
ALTER TABLE servers ADD COLUMN IF NOT EXISTS last_live_critical_at timestamp(6);
ALTER TABLE servers ADD COLUMN IF NOT EXISTS status_source varchar(10) DEFAULT 'MANUAL' NOT NULL;
ALTER TABLE transaction_traces ADD COLUMN IF NOT EXISTS response_code varchar(20);
ALTER TABLE transaction_traces ADD COLUMN IF NOT EXISTS reject_reason varchar(255);
ALTER TABLE transaction_traces ADD COLUMN IF NOT EXISTS updated_at timestamp(6);
ALTER TABLE transaction_hops ADD COLUMN IF NOT EXISTS response_code varchar(20);
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS reason_code varchar(40);
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS attempts integer DEFAULT 0 NOT NULL;
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS next_retry_at timestamp(6);
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS duplicate_of_job_id bigint;
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS extends_job_id bigint;
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS start_offset bigint DEFAULT 0 NOT NULL;
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS prefix_length bigint DEFAULT 0 NOT NULL;
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS prefix_sha256 varchar(64);
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS source_path varchar(512);
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS archive_path varchar(1024);
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS historical_error_count bigint DEFAULT 0 NOT NULL;
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS redacted_count bigint DEFAULT 0 NOT NULL;
ALTER TABLE ingestion_jobs ADD COLUMN IF NOT EXISTS future_dated_count bigint DEFAULT 0 NOT NULL;

UPDATE servers SET status_source = 'AUTO' WHERE status = 'DEGRADED';
UPDATE transaction_traces SET updated_at = COALESCE(end_time, created_at) WHERE updated_at IS NULL AND status = 'IN_PROGRESS';

ALTER TABLE ingestion_jobs ALTER COLUMN server_name SET NULL;
ALTER TABLE ingestion_jobs ALTER COLUMN log_format SET NULL;
ALTER TABLE ingestion_jobs ALTER COLUMN checksum_sha256 SET NULL;

CREATE INDEX IF NOT EXISTS idx_tx_trace_status_updated ON transaction_traces (status, updated_at);
CREATE INDEX IF NOT EXISTS idx_job_server_status ON ingestion_jobs (server_name, status, id);
CREATE INDEX IF NOT EXISTS idx_job_status_retry ON ingestion_jobs (status, next_retry_at);
