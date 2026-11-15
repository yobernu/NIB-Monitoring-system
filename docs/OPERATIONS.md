# Operations Guide — NiB Monitor

Audience: Linux administrators, DBAs and the operations team running NiB Monitor after go-live.
Installation: [GO_LIVE_RUNBOOK.md](GO_LIVE_RUNBOOK.md). Using the console: [../UPDATED_USER_GUIDE.md](../UPDATED_USER_GUIDE.md).

---

## 1. Service at a glance

| Item | Location / command |
| :--- | :--- |
| Service | `systemctl status|start|stop|restart nib-monitor` (user `nibmon`) |
| Application JAR | `/opt/nib-monitor/nib-monitor.jar` (previous versions kept as `*.previous`) |
| Configuration | `/etc/nib-monitor/nib-monitor.env` (root, 600) |
| Data | `/var/lib/nib-monitor/spool` (uploads in progress), `/var/lib/nib-monitor/watch/incoming` (watched folder) |
| Logs | `/var/log/nib-monitor/nib-monitor.log`, `/var/log/nib-monitor/security-audit.log`; start-up output in `journalctl -u nib-monitor` |
| Backups | `/var/backups/nib-monitor`, timer `nib-monitor-backup.timer` (01:30) |
| Listening | `127.0.0.1:8080`, published through nginx on 443 |

---

## 2. Health and monitoring

| Endpoint | Access | Use |
| :--- | :--- | :--- |
| `GET /actuator/health` | public | `UP` / `DOWN` only — for the bank's monitoring system |
| same, with an administrator's bearer token | ROLE_ADMIN | Components: `db`, `diskSpace`, `logWatcher` (watch folders readable and writable), `ingestion` (spool folder writable, queued and running jobs), `mail` (only when e-mail alerts are enabled) |
| `GET /actuator/health/liveness` | public | Process alive |
| `GET /actuator/health/readiness` | public | Ready to serve, including the database |
| `GET /actuator/info` | public | Application name and version |

No other actuator endpoint is exposed, and nginx returns 404 for everything else under `/actuator`.

Recommended alerts in the bank's monitoring system:

| Condition | Severity |
| :--- | :--- |
| `/actuator/health` not `UP` for 2 minutes | Critical |
| systemd unit restarted more than 3 times per hour | High |
| Files older than 15 minutes in `watch/incoming/**` or any file in `watch/incoming/failed/` | High |
| No backup file newer than 26 hours in `/var/backups/nib-monitor` | High |
| Disk usage above 80 % on `/var/lib`, `/var/log` or the MySQL data volume | Medium |
| `LOGIN_BLOCKED` events in `security-audit.log` above the normal rate | Medium |

---

## 3. Logs

| File | Content | Rotation |
| :--- | :--- | :--- |
| `nib-monitor.log` | Application events and errors | Daily or at 50 MB, compressed, kept 30 days, 2 GB cap |
| `security-audit.log` | `SECURITY_AUDIT` events: logins and lockouts, password changes, account and role changes, unmasking, exports, look-ups by customer identifier, uploads, node changes, retention runs | Daily or at 50 MB, compressed, kept 365 days |

* Every log line, including stack traces, passes a masking converter that hides Ethiopian mobile numbers (`+2517…`, `+2519…`, `07…`, `09…`) and 10–16 digit account numbers. It does **not** mask e-mail addresses or names. Do not add logging of request bodies.
* User-supplied values are sanitised against log forging (line breaks and control characters replaced).
* The security-audit log is evidence. Ship it to the bank's SIEM or log archive and keep it per the bank's retention policy (at least as long as the 365-day local copy).
* In the `dev` and `test` profiles logs go to the console only.

---

## 4. Backup and restore

### 4.1 What is backed up
`nib-monitor-backup.sh` (via `nib-monitor-backup.timer`, daily 01:30) runs `mysqldump --single-transaction` as `nib_backup`@localhost (privileges SELECT, SHOW VIEW, TRIGGER, EVENT). The dump is gzipped, encrypted with `openssl enc -aes-256-cbc -pbkdf2` using `/etc/nib-monitor/backup.key`, written with a `.sha256` checksum, and kept for 14 days.

Configuration: `/etc/nib-monitor/backup.env`, `/etc/nib-monitor/backup.my.cnf`, `/etc/nib-monitor/backup.key` (all root, 600). The key is as sensitive as the database; a copy belongs in the bank's key escrow. Copy the backup files off the server (bank backup system) daily.

Also back up `/etc/nib-monitor/` (configuration and keys) through the bank's secured configuration backup. Files in `watch/` are transient and need no backup.

Check the last run:
```bash
systemctl list-timers nib-monitor-backup.timer
journalctl -u nib-monitor-backup.service -n 20
```

### 4.2 Restore procedure
Test it at least monthly on a scratch server or schema:

```bash
f=/var/backups/nib-monitor/nib-monitor_niB_mOnitor_<timestamp>.sql.gz.enc
sha256sum -c "$f.sha256"
mysql --defaults-extra-file=/root/admin.my.cnf -e "CREATE DATABASE nib_restore_test CHARACTER SET utf8mb4"
openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -pass file:/etc/nib-monitor/backup.key -in "$f" \
  | gunzip | mysql --defaults-extra-file=/root/admin.my.cnf nib_restore_test
mysql --defaults-extra-file=/root/admin.my.cnf -e "SELECT COUNT(*) FROM nib_restore_test.logs; \
  SELECT COUNT(*) FROM nib_restore_test.pii_audit_logs; SELECT MAX(version) FROM nib_restore_test.flyway_schema_history"
```
The dump includes the PII-audit triggers. For a real restore: stop the service, restore into the production schema (empty), recreate the accounts with `01-create-schema-and-accounts.sql` if they were lost (and `02-grant-runtime-privileges.sql` if the installation uses table-level grants), start the service, and run the smoke tests in the runbook (§2.6).

---

## 5. Ingestion jobs

### 5.1 Watched folder
```
/var/lib/nib-monitor/watch/incoming/
  <node-name>/        files for that node (format from the node's settings); only registered nodes are read
  *.log|*.txt|*.csv   flat files: node detected from the file name (superapp, wso2/esb, t24/core, ethswitch/ips/gw)
  processing/         claimed files currently being ingested
  processed/          finished files (time-stamped); DUPLICATE_* = identical file already ingested for that node
  failed/             files whose job failed (see the job's message)
```
* A file is taken only after it has not changed for 2 seconds. Senders should still write to a temporary name and rename at the end.
* `processed/` and `failed/` hold raw log copies (customer data). With retention enabled (`NIB_RETENTION_ENABLED=true`) the nightly purge deletes archived files older than `NIB_RETENTION_LOGS_DAYS`, like the log rows themselves. Without retention, clean them per the bank's policy, e.g. `find /var/lib/nib-monitor/watch/incoming/processed -type f -mtime +180 -delete`.
* After a crash or restart, files in `processing/` resume after the last committed chunk; nothing is lost or stored twice.
* To retry a file from `failed/`, fix the cause and move it back to `incoming/<node>/`. The new job continues from where the failed one stopped.

### 5.2 Uploads
Operators upload `.log`/`.txt` files up to 50 MB in the console. Files are copied to `/var/lib/nib-monitor/spool` (owner-only) and deleted when the job ends; orphaned copies are removed at start-up. At most `NIB_INGESTION_MAX_QUEUED` (20) uploads can wait; beyond that users get "queue full".

### 5.3 Job states and counters
`QUEUED → RUNNING → COMPLETED | FAILED`. Counters: *ingested* (stored), *filtered* (infrastructure noise, by design), *skipped* (unparseable or rejected lines). A high *skipped* count usually means the node's log format setting is wrong. Recent jobs are on the Servers page; the API is `GET /api/ingestion/jobs`.

### 5.4 Throughput
Lines are written 500 per transaction with multi-row inserts. Throughput depends mainly on MySQL: with a small InnoDB buffer pool (the 128 MB default) it falls sharply once the tables reach millions of rows. Size `innodb_buffer_pool_size` to hold the hot indexes: at least 2 GB per million stored lines. `nib.ingestion.workers` (default 1) may be raised to 2–4 on a strong database server.

---

## 6. Data retention

Disabled by default. Enable with `NIB_RETENTION_ENABLED=true` and set `NIB_RETENTION_LOGS_DAYS`, `NIB_RETENTION_TRACES_DAYS`, `NIB_RETENTION_ALERTS_DAYS` as decided by compliance, then restart.
* Runs daily at 02:30 in batches of 5,000 rows; administrators can view the policy and the last run (`GET /api/admin/retention`) or start a run (`POST /api/admin/retention/run`).
* Deletes: log lines older than the log age; traces (and hops) older than the trace age; alerts older than the alert age that are acknowledged and not linked to an incident; finished ingestion-job records older than the log age.
* Never deletes: the PII audit log, incidents, users, roles, configuration.
* Every run is written to `security-audit.log` (`RETENTION_PURGE`). Node log counters are re-based automatically within 10 minutes.

---

## 7. Adding a node and the metrics agent

1. An administrator adds the node on the Servers page (name `^[a-z0-9][a-z0-9-]{2,63}$`, address, environment, type, log format).
2. Create the folder `/var/lib/nib-monitor/watch/incoming/<node-name>/` (owner `nibmon`) and arrange log delivery from the node.
3. Metrics (optional): create an account for the node with a role holding only `SERVERS_MANAGE`, sign in once to set its password, then on the node install `deploy/node-metrics-agent.sh` in `/opt/nib-monitor/` and create `/etc/nib-monitor/agent.env` (root, 600):
   ```
   NIB_MONITOR_URL=https://monitor.nibbank.et
   NIB_NODE_NAME=<node-name>
   NIB_AGENT_USERNAME=<agent account>
   NIB_AGENT_PASSWORD=<its password>
   NIB_CA_BUNDLE=/etc/nib-monitor/ca.pem      # internal CA, if needed
   ```
   Schedule it every minute: `* * * * * /opt/nib-monitor/node-metrics-agent.sh >> /var/log/nib-metrics-agent.log 2>&1`.
4. A node can be deleted only while it has no stored logs; otherwise mark it OFFLINE.

---

## 8. Upgrades

1. Read the release notes (new environment variables, new tables needing grants).
2. Take a backup (`systemctl start nib-monitor-backup.service`) and confirm it.
3. `sudo ./deploy/install.sh /path/to/new.jar` (keeps configuration and data, saves the previous JAR).
4. `sudo systemctl restart nib-monitor` and watch `journalctl -u nib-monitor -f`: Flyway applies only the new migrations, then Hibernate validates the schema.
5. Only if the installation uses the optional table-level grants (`02-grant-runtime-privileges.sql`) and the release adds tables: run the updated script **before** step 4. With the default schema-level grant nothing is needed.
6. Run the smoke tests (runbook §2.6).

Schema rules: the schema changes only through Flyway migrations in `db/migration/mysql`. Applied migrations are never edited (Flyway's checksum validation stops the start-up), and nobody alters tables by hand. The application refuses to start in production with `ddl-auto` other than `validate`/`none` or with Flyway clean enabled.

Rollback: restore the pre-upgrade backup and reinstall the previous JAR together. Migrations are not reversed in place.

---

## 9. Troubleshooting

| Symptom | Likely cause | Action |
| :--- | :--- | :--- |
| Service does not start: `Unsafe production configuration` | Development secret, demo seeding, `ddl-auto`, Flyway clean | Fix the env file as the message says |
| Start fails: `NIB_JWT_SECRET` / `NIB_AES_MASTER_KEY` format | Missing or malformed key | Regenerate (`openssl rand -base64 64` / `openssl rand -hex 32`) |
| Start fails: `Schema-validation: missing ...` or access denied on a table | Table-level grants (`02-*.sql`) in use and a new table not granted; or the schema was changed outside Flyway | Re-run the updated `02-grant-runtime-privileges.sql`; check `flyway_schema_history` |
| Start fails: `Validate failed: Migration checksum mismatch` | An applied migration file was modified | Restore the original file from the release; never edit applied migrations |
| Start fails creating triggers, or `A previous database migration failed` | Binary logging without `log_bin_trust_function_creators`, or another migration error | Fix the cause, start once with `NIB_FLYWAY_REPAIR=true`, then remove it (runbook §1.5 step 3) |
| Health `logWatcher` DOWN | Watch folder missing or not writable by `nibmon` | Recreate it with owner `nibmon`; check `ReadWritePaths` in the unit file |
| Health `ingestion` DOWN | Spool folder not writable or full disk | Fix permissions or space |
| Files stay in `incoming/` | Still being written (mtime changes), node sub-folder not a registered node, unsupported extension | Check the file and node name; see `nib-monitor.log` |
| Many *skipped* lines | Wrong log format configured for the node | Edit the node's log format; re-deliver the file |
| Upload "queue full" | Many large uploads waiting | Wait, or raise `NIB_INGESTION_MAX_QUEUED` / `nib.ingestion.workers` |
| Slow Logs page | Search for a very common word, or undersized buffer pool | Narrow the search; size MySQL (§5.4) |
| E-mail never arrives | `NIB_ALERT_EMAIL_ENABLED=false`, relay unreachable, STARTTLS refused | The alert shows the dispatch error; check SMTP settings and firewall |
| Users locked out | 5 failed attempts in 15 minutes | Wait 15 minutes, or an admin resets the password (clears the lock) |
| Everyone signed out | `NIB_JWT_SECRET` changed, or service restarted with a new secret | Expected; sign in again |
| Client IP in the audit is `127.0.0.1` | `NIB_FORWARD_HEADERS_STRATEGY` not `native` | Set it and restart |
