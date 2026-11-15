-- =====================================================================================
-- V2 — Phase 3: ingestion throughput, query performance and database-level integrity.
--
-- Runs with the migration account (NIB_FLYWAY_USER, defaults to the application account).
-- Needs CREATE, ALTER, INDEX, DROP and TRIGGER on the schema. The application account itself
-- needs no DDL privilege at runtime.
-- =====================================================================================

-- -------------------------------------------------------------------------------------
-- 1. FR-4.4  The PII audit ledger is append-only, enforced by the database.
--    (Previously installed by the application at start-up; now owned by the migration.)
-- -------------------------------------------------------------------------------------
DROP TRIGGER IF EXISTS trg_pii_audit_no_update;
CREATE TRIGGER trg_pii_audit_no_update BEFORE UPDATE ON pii_audit_logs FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'pii_audit_logs is append-only';

DROP TRIGGER IF EXISTS trg_pii_audit_no_delete;
CREATE TRIGGER trg_pii_audit_no_delete BEFORE DELETE ON pii_audit_logs FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'pii_audit_logs is append-only';

-- -------------------------------------------------------------------------------------
-- 2. Pooled key blocks (entity/IdBlocks.java) so Hibernate can batch INSERTs.
--    Hibernate's pooled optimizer hands out [next_val - 499, next_val] first, so every seed
--    is placed well above the current maximum key (gaps are harmless).
-- -------------------------------------------------------------------------------------
CREATE TABLE id_generators (
  gen_name varchar(255) not null,
  next_val bigint,
  primary key (gen_name)
) engine=InnoDB default charset=utf8mb4;

INSERT INTO id_generators (gen_name, next_val) SELECT 'logs', COALESCE(MAX(id), 0) + 1001 FROM logs;
INSERT INTO id_generators (gen_name, next_val) SELECT 'transaction_traces', COALESCE(MAX(id), 0) + 1001 FROM transaction_traces;
INSERT INTO id_generators (gen_name, next_val) SELECT 'transaction_hops', COALESCE(MAX(id), 0) + 1001 FROM transaction_hops;
INSERT INTO id_generators (gen_name, next_val) SELECT 'alerts', COALESCE(MAX(id), 0) + 1001 FROM alerts;

-- -------------------------------------------------------------------------------------
-- 3. Ingestion jobs: async uploads, watcher files, checksum de-duplication, crash-safe resume.
-- -------------------------------------------------------------------------------------
CREATE TABLE ingestion_jobs (
  id bigint not null auto_increment,
  source varchar(20) not null,
  status varchar(20) not null,
  file_name varchar(255) not null,
  server_name varchar(100) not null,
  log_format varchar(50) not null,
  is_online bit not null,
  checksum_sha256 varchar(64) not null,
  spool_path varchar(1024),
  total_bytes bigint not null,
  processed_bytes bigint not null,
  lines_read bigint not null,
  ingested_count bigint not null,
  filtered_count bigint not null,
  skipped_count bigint not null,
  error_message varchar(500),
  created_by varchar(50),
  created_at datetime(6) not null,
  started_at datetime(6),
  finished_at datetime(6),
  updated_at datetime(6) not null,
  primary key (id)
) engine=InnoDB default charset=utf8mb4;
CREATE INDEX idx_job_checksum ON ingestion_jobs (checksum_sha256, server_name);
CREATE INDEX idx_job_status_created ON ingestion_jobs (status, created_at);

-- -------------------------------------------------------------------------------------
-- 4. Query indexes.
--    Single-column indexes on low-selectivity columns are replaced by composites that also
--    serve "newest first" ordering. Drops are conditional because databases baselined from a
--    Hibernate-managed schema may differ slightly.
-- -------------------------------------------------------------------------------------
SET @ddl := (SELECT IF(COUNT(*) > 0, 'DROP INDEX idx_log_server ON logs', 'DO 0')
             FROM information_schema.statistics
             WHERE table_schema = DATABASE() AND table_name = 'logs' AND index_name = 'idx_log_server');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) > 0, 'DROP INDEX idx_log_level ON logs', 'DO 0')
             FROM information_schema.statistics
             WHERE table_schema = DATABASE() AND table_name = 'logs' AND index_name = 'idx_log_level');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) > 0, 'DROP INDEX idx_log_is_online ON logs', 'DO 0')
             FROM information_schema.statistics
             WHERE table_schema = DATABASE() AND table_name = 'logs' AND index_name = 'idx_log_is_online');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) > 0, 'DROP INDEX idx_log_service ON logs', 'DO 0')
             FROM information_schema.statistics
             WHERE table_schema = DATABASE() AND table_name = 'logs' AND index_name = 'idx_log_service');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) > 0, 'DROP INDEX idx_log_timestamp ON logs', 'DO 0')
             FROM information_schema.statistics
             WHERE table_schema = DATABASE() AND table_name = 'logs' AND index_name = 'idx_log_timestamp');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) > 0, 'DROP INDEX idx_tx_trace_status ON transaction_traces', 'DO 0')
             FROM information_schema.statistics
             WHERE table_schema = DATABASE() AND table_name = 'transaction_traces' AND index_name = 'idx_tx_trace_status');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- Newest-first paging, and index-only scans for the trend chart and the burst alert rule
CREATE INDEX idx_log_ts_level_server ON logs (timestamp, log_level, server_name);
CREATE INDEX idx_log_server_ts ON logs (server_name, timestamp);
CREATE INDEX idx_log_level_ts ON logs (log_level, timestamp);
CREATE INDEX idx_log_online_level_ts ON logs (is_online, log_level, timestamp);
-- Exact customer look-ups (Logs search "Account or phone")
CREATE INDEX idx_log_account ON logs (account_number);
CREATE INDEX idx_log_phone ON logs (phone_number);

CREATE INDEX idx_tx_trace_status_start ON transaction_traces (status, start_time);
CREATE INDEX idx_alert_ack_created ON alerts (acknowledged, created_at);
CREATE INDEX idx_pii_audit_record ON pii_audit_logs (record_id);
CREATE INDEX idx_incident_alert ON incidents (alert_id);

-- -------------------------------------------------------------------------------------
-- 5. Full-text search over log messages and service names (replaces LIKE '%term%' scans).
--    Built without a stopword list so that words like "for" or "not" stay searchable.
-- -------------------------------------------------------------------------------------
SET SESSION innodb_ft_enable_stopword = OFF;
CREATE FULLTEXT INDEX ft_logs_message_service ON logs (message, service_name);
SET SESSION innodb_ft_enable_stopword = ON;
