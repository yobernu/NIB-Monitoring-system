-- =====================================================================================
-- NiB Monitor — database and accounts (run once by a DBA, as an administrative user).
--
--   nib_migrator : schema owner used ONLY for Flyway migrations at start-up (SPRING_FLYWAY_USER)
--   nib_app      : runtime account, data access only (no DDL; cannot drop the audit triggers)
--   nib_backup   : read-only account for deploy/backup/nib-monitor-backup.sh
--
-- Replace the host pattern ('10.10.%') with the application/backup server addresses and the
-- passwords with generated ones (openssl rand -base64 24). Require TLS on every account.
-- =====================================================================================

CREATE DATABASE IF NOT EXISTS niB_mOnitor CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE USER IF NOT EXISTS 'nib_migrator'@'10.10.%' IDENTIFIED BY 'REPLACE_WITH_GENERATED_PASSWORD' REQUIRE SSL;
CREATE USER IF NOT EXISTS 'nib_app'@'10.10.%'      IDENTIFIED BY 'REPLACE_WITH_GENERATED_PASSWORD' REQUIRE SSL;
CREATE USER IF NOT EXISTS 'nib_backup'@'localhost' IDENTIFIED BY 'REPLACE_WITH_GENERATED_PASSWORD';

-- Migrations create/alter tables, indexes and the PII-audit triggers, and maintain Flyway's history table.
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES, TRIGGER
  ON niB_mOnitor.* TO 'nib_migrator'@'10.10.%';
-- REQUIRED when binary logging is enabled (MySQL 8 default): migration V2 creates the PII-audit
-- triggers, which a non-SUPER account may only do with this setting. Without it the first start stops
-- with an explicit message; set it, then start once with NIB_FLYWAY_REPAIR=true.
SET PERSIST log_bin_trust_function_creators = 1;

-- Consistent online dumps (--single-transaction --no-tablespaces)
GRANT SELECT, SHOW VIEW, TRIGGER, EVENT ON niB_mOnitor.* TO 'nib_backup'@'localhost';

-- Runtime: data access only. Schema-level grants also cover tables added by future migrations.
-- UPDATE/DELETE on pii_audit_logs is rejected by the V2 triggers for this account.
-- Optional hardening after the first start: 02-grant-runtime-privileges.sql (table-level grants).
GRANT SELECT, INSERT, UPDATE, DELETE ON niB_mOnitor.* TO 'nib_app'@'10.10.%';
