-- H2 mirror of V7. H2 has no multi-table UPDATE ... JOIN, so the same rule is written as a correlated subquery.

UPDATE logs
   SET channel = (SELECT t.channel FROM transaction_traces t WHERE t.transaction_id = logs.transaction_id)
 WHERE transaction_id IS NOT NULL
   AND EXISTS (SELECT 1 FROM transaction_traces t
                WHERE t.transaction_id = logs.transaction_id
                  AND t.channel IS NOT NULL
                  AND (logs.channel IS NULL OR logs.channel <> t.channel));

UPDATE logs
   SET channel = NULL
 WHERE channel IS NOT NULL
   AND (transaction_id IS NULL OR transaction_id = '');
