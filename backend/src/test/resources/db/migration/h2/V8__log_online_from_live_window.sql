-- H2 mirror of V8. H2 has no multi-table UPDATE ... JOIN, so the window and the node's interval are read as
-- scalar sub-queries instead of being joined in.

UPDATE logs
   SET is_online = CASE
       WHEN COALESCE((SELECT CAST(setting_value AS INT) FROM app_settings
                       WHERE setting_key = 'alerts.live-window-minutes'), 15) = 0 THEN TRUE
       WHEN DATEDIFF('MINUTE', timestamp, created_at)
            <= COALESCE((SELECT CAST(setting_value AS INT) FROM app_settings
                          WHERE setting_key = 'alerts.live-window-minutes'), 15)
             + COALESCE((SELECT s.expected_interval_minutes FROM servers s WHERE s.name = logs.server_name), 0)
       THEN TRUE
       ELSE FALSE END
 WHERE is_online = TRUE;
