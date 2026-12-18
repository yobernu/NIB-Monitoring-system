-- =====================================================================================
-- V5 — run-time settings owned by the database.
--
-- The operational parameters that used to be fixed in application.yml (alert thresholds, ingestion limits,
-- retention periods, sign-in lockout, log query bounds) live here and are edited by administrators on the
-- settings page. Rows are seeded on the first start after this migration, from the matching nib.* property
-- when the deployment still sets one, otherwise from the shipped default.
--
-- Nothing secret belongs in this table: secrets stay AES-encrypted in system_configs.
-- Guarded (re-runnable). Rollback to a release before V5 needs no data change (the table is ignored).
-- =====================================================================================

CREATE TABLE IF NOT EXISTS app_settings (
    id            bigint       NOT NULL AUTO_INCREMENT,
    setting_key   varchar(120) NOT NULL,
    setting_value varchar(500) NOT NULL,
    updated_at    datetime(6)  NOT NULL,
    updated_by    varchar(50)  NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

SET @ddl := (SELECT IF(COUNT(*) = 0, 'CREATE UNIQUE INDEX idx_app_setting_key ON app_settings (setting_key)', 'DO 0')
             FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'app_settings' AND index_name = 'idx_app_setting_key');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
