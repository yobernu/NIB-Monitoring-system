-- =====================================================================================
-- V3 — node ingestion profiles, response codes on traces, watcher job states.
--
-- No DDL on the large `logs` table. Every step is guarded, so the script can run again after a
-- failed attempt (NIB_FLYWAY_REPAIR=true). Rollback to a release before V3: first run
--   UPDATE ingestion_jobs SET status = 'FAILED' WHERE status IN ('CLAIMING','RETRYING','REJECTED','DUPLICATE');
-- =====================================================================================

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN pipeline_order int NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'pipeline_order');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN terminal_hop bit NOT NULL DEFAULT b''0''', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'terminal_hop');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN channel varchar(50) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'channel');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN file_name_patterns varchar(255) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'file_name_patterns');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN time_zone varchar(64) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'time_zone');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN min_level varchar(10) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'min_level');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN expected_interval_minutes int NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'expected_interval_minutes');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN last_file_received_at datetime(6) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'last_file_received_at');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN last_live_critical_at datetime(6) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'last_live_critical_at');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN status_source varchar(10) NOT NULL DEFAULT ''MANUAL''', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'status_source');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE transaction_traces ADD COLUMN response_code varchar(20) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'transaction_traces' AND column_name = 'response_code');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE transaction_traces ADD COLUMN reject_reason varchar(255) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'transaction_traces' AND column_name = 'reject_reason');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE transaction_traces ADD COLUMN updated_at datetime(6) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'transaction_traces' AND column_name = 'updated_at');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE transaction_hops ADD COLUMN response_code varchar(20) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'transaction_hops' AND column_name = 'response_code');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN reason_code varchar(40) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'reason_code');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN attempts int NOT NULL DEFAULT 0', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'attempts');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN next_retry_at datetime(6) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'next_retry_at');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN duplicate_of_job_id bigint NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'duplicate_of_job_id');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN extends_job_id bigint NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'extends_job_id');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN start_offset bigint NOT NULL DEFAULT 0', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'start_offset');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN prefix_length bigint NOT NULL DEFAULT 0', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'prefix_length');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN prefix_sha256 varchar(64) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'prefix_sha256');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN source_path varchar(512) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'source_path');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN archive_path varchar(1024) NULL', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'archive_path');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN historical_error_count bigint NOT NULL DEFAULT 0', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'historical_error_count');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN redacted_count bigint NOT NULL DEFAULT 0', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'redacted_count');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE ingestion_jobs ADD COLUMN future_dated_count bigint NOT NULL DEFAULT 0', 'DO 0')
             FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND column_name = 'future_dated_count');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- A node that is DEGRADED today was degraded by ingestion (the only automatic source so far)
UPDATE servers SET status_source = 'AUTO' WHERE status = 'DEGRADED';
UPDATE transaction_traces SET updated_at = COALESCE(end_time, created_at) WHERE updated_at IS NULL AND status = 'IN_PROGRESS';

-- Watcher jobs are registered before a file is routed or hashed
ALTER TABLE ingestion_jobs MODIFY server_name varchar(100) NULL;
ALTER TABLE ingestion_jobs MODIFY log_format varchar(50) NULL;
ALTER TABLE ingestion_jobs MODIFY checksum_sha256 varchar(64) NULL;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'CREATE INDEX idx_tx_trace_status_updated ON transaction_traces (status, updated_at)', 'DO 0')
             FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'transaction_traces' AND index_name = 'idx_tx_trace_status_updated');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'CREATE INDEX idx_job_server_status ON ingestion_jobs (server_name, status, id)', 'DO 0')
             FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND index_name = 'idx_job_server_status');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'CREATE INDEX idx_job_status_retry ON ingestion_jobs (status, next_retry_at)', 'DO 0')
             FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'ingestion_jobs' AND index_name = 'idx_job_status_retry');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
