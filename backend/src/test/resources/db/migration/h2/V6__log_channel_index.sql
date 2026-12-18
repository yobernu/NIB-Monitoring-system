-- H2 mirror of the MySQL V6 migration (see MigrationParityTest).
CREATE INDEX IF NOT EXISTS idx_log_channel_ts ON logs (channel, timestamp);
