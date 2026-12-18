-- =====================================================================================
-- V7 — a log line carries its transaction's channel, not its node's.
--
-- Until now logs.channel was copied from the node that wrote the line, so one transfer handled by four nodes was
-- stored under four different "channels" and the column said no more than server_name already did. A channel is a
-- property of the transaction — how it reached the bank — so from now on every line of a transaction carries the
-- channel of its first hop (the same value transaction_traces.channel already holds), and a line that belongs to
-- no transaction carries none.
--
-- This migration brings stored rows into line with that rule. It is re-runnable: both statements skip rows that
-- are already correct. On a large logs table it rewrites one row per transactional entry, so run it in a
-- maintenance window and expect it to be the slow step of the upgrade (see docs/OPERATIONS.md).
-- =====================================================================================

-- 1. Transactional lines take the channel of their trace (idx_log_tx_id drives the join).
UPDATE logs l
  JOIN transaction_traces t ON t.transaction_id = l.transaction_id
   SET l.channel = t.channel
 WHERE t.channel IS NOT NULL
   AND (l.channel IS NULL OR l.channel <> t.channel);

-- 2. Lines without a transaction have no channel to report.
UPDATE logs
   SET channel = NULL
 WHERE channel IS NOT NULL
   AND (transaction_id IS NULL OR transaction_id = '');
