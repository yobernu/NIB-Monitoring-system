-- =====================================================================================
-- V9 — each administrator's own view of the settings page.
--
-- The settings page lists 38 parameters, most of them chosen once when the system is commissioned. From this
-- release an administrator can put the ones they do not work with out of the way; this table records what each
-- of them hid. It is a view preference and nothing more: a hidden parameter keeps its value, the services that
-- read it are unaffected, and the page's Hidden view brings any of it back.
--
-- Rows are per administrator, so no administrator can take a control away from a colleague. A username is kept
-- as text rather than as a foreign key: accounts are deleted softly (users.deleted_at), so there is nothing to
-- cascade, and a preference left by an account that is gone hides nothing from anyone.
--
-- Guarded (re-runnable). Rollback to a release before V9 needs no data change: the table is simply ignored and
-- every administrator sees the whole page again.
-- =====================================================================================

CREATE TABLE IF NOT EXISTS app_settings_hidden (
    id          bigint       NOT NULL AUTO_INCREMENT,
    username    varchar(50)  NOT NULL,
    setting_key varchar(120) NOT NULL,
    hidden_at   datetime(6)  NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Unique so hiding the same parameter twice cannot double up. Its leftmost column also serves the only query
-- made of this table: everything one administrator hid.
SET @ddl := (SELECT IF(COUNT(*) = 0, 'CREATE UNIQUE INDEX idx_app_settings_hidden_user_key ON app_settings_hidden (username, setting_key)', 'DO 0')
             FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'app_settings_hidden' AND index_name = 'idx_app_settings_hidden_user_key');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
