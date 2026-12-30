-- =====================================================================================
-- V8 — Online / History says how the entry arrived, not which code path stored it.
--
-- Until now logs.is_online was true for everything the watcher and the upload endpoint stored and false only for
-- development sample data (RAD FR-3.3), which left the Logs page's History mode empty in any real deployment.
-- From this release each entry is classified as it is stored, by the rule the alert pipeline already used: an
-- entry is live when its time stamp is no older than the "Live window" setting plus the node's expected delivery
-- interval at the moment its file arrived. A back-filled archive is therefore history, the tail of today's file
-- is live, and both can come out of the same delivery.
--
-- This brings stored rows into line with that rule, using created_at (the moment the row was written) as the
-- arrival time. Rows that are already history — sample data — keep that, so only is_online = TRUE is examined.
-- Re-runnable: running it again reaches the same answer.
-- =====================================================================================

SET @window := IFNULL((SELECT CAST(setting_value AS SIGNED) FROM app_settings
                        WHERE setting_key = 'alerts.live-window-minutes'), 15);

UPDATE logs l
  LEFT JOIN servers s ON s.name = l.server_name
   SET l.is_online = (@window = 0
                      OR TIMESTAMPDIFF(MINUTE, l.timestamp, l.created_at) <= @window + IFNULL(s.expected_interval_minutes, 0))
 WHERE l.is_online = TRUE;
