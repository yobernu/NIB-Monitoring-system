-- FR-4.4: make the PII audit ledger append-only at the database level.
-- Installed automatically at start-up when the application's DB user has the TRIGGER privilege;
-- otherwise a DBA runs this script once against the niB_mOnitor schema.
--
-- Recommended additionally: the application DB user should have only INSERT and SELECT on pii_audit_logs:
--   REVOKE UPDATE, DELETE ON niB_mOnitor.pii_audit_logs FROM 'nib_monitor'@'%';

DROP TRIGGER IF EXISTS trg_pii_audit_no_update;
CREATE TRIGGER trg_pii_audit_no_update BEFORE UPDATE ON pii_audit_logs FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'pii_audit_logs is append-only';

DROP TRIGGER IF EXISTS trg_pii_audit_no_delete;
CREATE TRIGGER trg_pii_audit_no_delete BEFORE DELETE ON pii_audit_logs FOR EACH ROW
  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'pii_audit_logs is append-only';
