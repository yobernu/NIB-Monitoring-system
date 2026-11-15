-- =====================================================================================
-- V1.1 — upgrade databases created by NiB Monitor releases that predate Flyway.
--
-- Those schemas were evolved by Hibernate (ddl-auto=update) and are baselined at V1, but a
-- database last started with an older release lacks the columns added since then. Every step
-- below is conditional, so this script is a no-op on schemas created by V1 itself.
-- =====================================================================================

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE alerts ADD COLUMN rule_key varchar(150)', 'DO 0')
             FROM information_schema.columns
             WHERE table_schema = DATABASE() AND table_name = 'alerts' AND column_name = 'rule_key');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE alerts ADD COLUMN incident_id bigint', 'DO 0')
             FROM information_schema.columns
             WHERE table_schema = DATABASE() AND table_name = 'alerts' AND column_name = 'incident_id');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN cpu_percent float(53)', 'DO 0')
             FROM information_schema.columns
             WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'cpu_percent');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN memory_percent float(53)', 'DO 0')
             FROM information_schema.columns
             WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'memory_percent');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN disk_percent float(53)', 'DO 0')
             FROM information_schema.columns
             WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'disk_percent');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE servers ADD COLUMN metrics_updated_at datetime(6)', 'DO 0')
             FROM information_schema.columns
             WHERE table_schema = DATABASE() AND table_name = 'servers' AND column_name = 'metrics_updated_at');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE users ADD COLUMN password_change_required bit', 'DO 0')
             FROM information_schema.columns
             WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'password_change_required');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE users ADD COLUMN credentials_updated_at datetime(6)', 'DO 0')
             FROM information_schema.columns
             WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'credentials_updated_at');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE users ADD COLUMN last_login_at datetime(6)', 'DO 0')
             FROM information_schema.columns
             WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'last_login_at');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'ALTER TABLE users ADD COLUMN deleted_at datetime(6)', 'DO 0')
             FROM information_schema.columns
             WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'deleted_at');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'CREATE INDEX idx_alert_rule_key ON alerts (rule_key)', 'DO 0')
             FROM information_schema.statistics
             WHERE table_schema = DATABASE() AND table_name = 'alerts' AND index_name = 'idx_alert_rule_key');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
