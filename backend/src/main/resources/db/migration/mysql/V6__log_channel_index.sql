-- =====================================================================================
-- V6 — the Logs page can filter by channel.
--
-- logs.channel has existed since V1 but was only ever read back with the row. Filtering by it, and listing the
-- channels that exist, both need an index; (channel, timestamp) also serves the newest-first paging the page does.
-- Guarded (re-runnable). No data change: existing rows keep the channel they were given at ingestion.
-- =====================================================================================

SET @ddl := (SELECT IF(COUNT(*) = 0, 'CREATE INDEX idx_log_channel_ts ON logs (channel, timestamp)', 'DO 0')
             FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'logs' AND index_name = 'idx_log_channel_ts');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
