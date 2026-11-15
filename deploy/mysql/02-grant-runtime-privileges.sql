-- =====================================================================================
-- NiB Monitor — OPTIONAL hardening of nib_app (run after the first start, when the tables exist).
--
-- Replaces the schema-level DML grant from 01-*.sql with table-level grants, so the PII audit
-- ledger is append-only for the application account at the privilege level as well as by the
-- V2 triggers. Trade-off: re-run this script (with the new tables added) whenever a release
-- adds a table, BEFORE starting that release.
-- =====================================================================================

REVOKE SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.* FROM 'nib_app'@'10.10.%';

GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.logs               TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.transaction_traces TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.transaction_hops   TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.alerts             TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.incidents          TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.ingestion_jobs     TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE         ON niB_mOnitor.id_generators      TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.servers            TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.users              TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.roles              TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.permissions        TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.user_roles         TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.role_permissions   TO 'nib_app'@'10.10.%';
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.system_configs     TO 'nib_app'@'10.10.%';
-- Append-only audit ledger (FR-4.4)
GRANT SELECT, INSERT                 ON niB_mOnitor.pii_audit_logs     TO 'nib_app'@'10.10.%';
-- Hibernate validates the schema at start-up; Flyway itself runs as nib_migrator
GRANT SELECT                         ON niB_mOnitor.flyway_schema_history TO 'nib_app'@'10.10.%';

-- Check: SHOW GRANTS FOR 'nib_app'@'10.10.%';
