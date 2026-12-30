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

> **A settings change can turn health DOWN.** `logWatcher` reports DOWN while any disk has less free space than
> *Settings → Ingestion → Minimum free disk*. Setting that floor above the space actually free makes the node
> unhealthy immediately and, two minutes later, pages whoever watches `/actuator/health`. The Settings page warns
> before saving such a value, but the check is advisory — it compares against free space at the moment the page
> was loaded.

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
| `security-audit.log` | `SECURITY_AUDIT` events: logins and lockouts, password changes, account and role changes, unmasking, exports, look-ups by customer identifier, uploads, node changes, retention runs, settings changes | Daily or at 50 MB, compressed, kept 365 days |

* Every log line, including stack traces, passes a masking converter that hides Ethiopian mobile numbers (`+2517…`, `+2519…`, `07…`, `09…`) and 10–16 digit account numbers. It does **not** mask e-mail addresses or names. Do not add logging of request bodies.
* User-supplied values are sanitised against log forging (line breaks and control characters replaced).
* **A settings change is recorded here only.** Each one writes `SETTING_CHANGED by=… key=… from=… to=…`, with
  `USER_UNLOCKED` and `LOGIN_LOCKOUTS_CLEARED` for the lockout actions. The in-app audit page covers PII access,
  not configuration, so a review of who loosened the sign-in lockout or shortened a retention period reads this
  file (or the SIEM copy of it).
* **Taking a parameter off the Settings page is not a settings change** and is deliberately not here: it changes
  no value and nothing the monitor does, and it narrows one administrator's own view of the page, never anyone
  else's. It is an ordinary `nib-monitor.log` line (`Settings page visibility changed by=…`). A parameter that
  someone has hidden still appears in `SETTING_CHANGED` the moment its value is changed.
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

## 5. Folder deliveries and ingestion jobs

### 5.1 Delivery contract (agree it with each node's owner)
* **Closed files or snapshots only.** Copy a file under a temporary name (`*.part`, `*.tmp`) and rename it when it is complete, or deliver rotated files once the application has closed them. A file is taken only after its size and modification time have not changed over two scans spanning 5 seconds; a file still being written is not picked up half-way, and one that keeps changing for 30 minutes raises a *Delivery stuck* alert.
* **One sub-folder per node**, named exactly as the node: `<watch>/<node-name>/…` (up to 4 folder levels below it, e.g. dated folders). Files dropped directly into `<watch>/` are attributed by the node's *file-name patterns*; a file that matches no node or several nodes is rejected — it is never attributed to a default node.
* **Accepted names:** `.log`, `.txt`, `.csv`, rotated (`app.log.1`, `app.log.2026-11-25`, `app.log.2026-11-25.3`) and gzip-compressed (`.gz`). Archives (`.zip`, `.7z`, `.rar`, `.tar`, `.tgz`) and other types are refused.
* **Each delivered log is ingested once.** Re-delivering the same content is recorded as a duplicate; delivering a longer copy of a log (a growing file copied again, or a rotated file that starts with the previous delivery) stores only the new part.
* **Folder permissions are the trust boundary:** whoever can write into `<watch>/<node>/` speaks for that node. `deploy/install.sh` creates the group `nibdeliver` (the service account is a member) and lets its members only *traverse* to the watch folder (no listing; spool, `processing/` and the archives stay private to `nibmon`). Create one delivery account per node with primary group `nibdeliver` and `umask 027`, and restrict it to its own node folder (e.g. an SFTP chroot or ACL on `<watch>/<node>/`). Node folders are created by the service with `NIB_WATCHER_NODE_FOLDER_PERMISSIONS` (default `rwxrwx---`); the service's `UMask=0077` would otherwise lock delivery accounts out.

### 5.2 Watch folder layout
```
/var/lib/nib-monitor/watch/incoming/
  <node-name>/...           deliveries for that node
  <node-name>/history/...   the same, but stored as history: an archive, not live telemetry
  *.log|*.txt|*.csv[.gz]    flat deliveries, routed by node file-name patterns
  processing/<node>/        claimed files being ingested           <job>_<name>
  processed/<node>/         ingested                                <job>_<name>
  failed/<node>/            ingestion failed — can be retried       <job>_<name>
  rejected/<node|_unrouted>/  not ingested (reason on the job)      <job>_<name>
  duplicates/<node>/        same content was already ingested       <job>_<name>
```
Every file that arrives gets a job row, including rejected and duplicate ones, so nothing disappears silently. The application folders are private to the service account.

**Ordinary deliveries do not need the history folder.** Each entry is classified as it is stored: live when it is no older than the *Live window* (Settings → Alert rules, default 15 minutes) plus the node's expected delivery interval at the moment the file arrived, otherwise history. A back-filled month is therefore history and today's tail is live, even in the same file, and only live failures alert. `<node>/history/` is the override for a file whose entries are recent but are not telemetry — a replay, a copy of a file already ingested elsewhere, a test extract: everything in it is stored as history and nothing in it alerts.

### 5.3 Safety checks
Before a file is claimed: symbolic links and files with other hard links are refused (a delivery account cannot make the service read files it was not given; files are opened without following links), as are files larger than the limit in **Settings → Folder watcher** (5 GiB), empty files, binary content, corrupt `.gz` files and decompression bombs (decompressed size limit and a 200:1 ratio limit). Passwords, PINs, OTPs, tokens and Authorization headers found in log text are replaced by `[REDACTED]` before anything is stored; the job shows how many entries were redacted. **If a source system logs credentials, have its owner rotate them** — redaction protects this system, not the source.

### 5.4 Node ingestion profile (Servers → edit node)
| Setting | Effect |
| :--- | :--- |
| Log format | The only parser used for the node's files; a file in another shape is rejected (`FORMAT_MISMATCH`) before anything is stored |
| File-name patterns | Up to 5 globs (`*superapp*`, `app-??.log`) for flat deliveries |
| Time zone | Zone of time stamps written without an offset (empty = the server's zone). A wrong zone shows as *dated in the future* on the job |
| Minimum level | INFO (drop DEBUG/TRACE — about 84 % of SuperApp NLog volume) or WARN; warnings and errors are always kept |
| Expected delivery interval | Alerts (*No telemetry*) when nothing arrives for twice this long, and widens the live alert window (errors in an hourly file still alert) |
| Channel, position, final hop | Channel of transactions **starting** on the node — every later hop of the same transaction is stored under it, so set it only on nodes customers actually reach (an ESB in the middle is better left empty); tie-break order of hops; a final hop (core, switch) completes a transaction |

### 5.5 Job states, counters and retry
`CLAIMING → QUEUED → RUNNING → COMPLETED`, or `RETRYING` (database unavailable; back-off 30 s doubling to 30 min, up to 8 attempts) → `FAILED`; `REJECTED` and `DUPLICATE` are final outcomes with a reason. At most one file per node runs at a time; `NIB_INGESTION_WORKERS` (default 3) nodes in parallel.

Counters: *stored*, *filtered* (framework chatter, below the minimum level — by design), *skipped* (entries that could not be read, with the reason in the server log), *secrets removed*, *dated in the future*, *older errors* (summarised in one alert). A high *skipped* count usually means a wrong log format or a new log layout on the node.

The **Ingestion** page (operators and administrators) shows each node's waiting files, work in progress, 24-hour outcomes, last delivery and silence, and the full job history with filters. *Retry* takes a failed file (continuing after what was stored) or a fixable rejected file (unknown or ambiguous node — the operator chooses the node; wrong format after the node's format was corrected; node re-registered) again as a new job; unsafe or unusable files must be delivered again. Uploaded files are not kept after their job: a failed upload must be uploaded again (it continues where it stopped).

### 5.6 Crash and restart
A crash never loses or duplicates an entry: progress is committed with every chunk at the exact byte offset after the last complete entry. At start-up, interrupted jobs are re-queued and resume there; a claim cut short is completed or undone; a file found in `processing/` without a job is taken again.

### 5.7 Uploads
Operators upload `.log`/`.txt` files up to 50 MB in the console **for a chosen node**. Files are copied to `/var/lib/nib-monitor/spool` (owner-only) and deleted when the job ends; orphaned copies are removed at start-up. At most **Settings → Ingestion → Upload queue depth** (20) uploads can wait.

### 5.8 Disk sizing and throughput
* Archives hold raw logs (customer data): plan for the daily delivery volume × the archive age in **Settings → Data retention** (the SuperApp node alone produces about 2 GB per day) plus room for `failed/`. `DISK_LOW` (critical alert, health DOWN) fires below the low-disk floor in **Settings → Ingestion** (2 GiB) on a watch folder or the spool.
* Entries are written 500 per transaction with multi-row inserts. Throughput depends mainly on MySQL: size `innodb_buffer_pool_size` to hold the hot indexes (at least 2 GB per million stored entries).

### 5.9 Troubleshooting deliveries
| Symptom | Likely cause / action |
| :--- | :--- |
| Job REJECTED `FORMAT_MISMATCH` | The node's log format is wrong or the node changed its layout. Check one line of the file against the format; correct the node and *Retry* |
| REJECTED `UNKNOWN_NODE` / `AMBIGUOUS_NODE` | Flat file matching no node / several nodes: deliver into the node's sub-folder, fix the patterns, or *Retry* choosing the node |
| *Delivery stuck* alert | A file keeps changing (written in place — use `*.part` + rename) or cannot be moved (folder permissions) |
| Many *dated in the future* | The node writes local time in another zone: set the node's time zone |
| *No telemetry* for a node | Delivery job on the node stopped; check the node, then the Ingestion page's last delivery |
| Job RETRYING | The database was unavailable; it continues by itself, or FAILS after 8 attempts with an alert |

**Rollback note:** a release before V3 does not know the job states CLAIMING, RETRYING, REJECTED and DUPLICATE. Before rolling back, run `UPDATE ingestion_jobs SET status = 'FAILED' WHERE status IN ('CLAIMING','RETRYING','REJECTED','DUPLICATE');` and move files out of `processing/`.

---

## 6. Data retention

Disabled by default. An administrator switches it on and sets the periods on **Administration → Settings → Data retention** (log, transaction, alert and archive ages, batch size and the purge schedule), as decided by compliance. The change applies at once — no restart.
* Runs on the configured schedule (02:30 by default) in batches of 5,000 rows. Administrators see the policy, its cut-off dates and the last run on **Administration → Data retention**, and can start a run there (typing PURGE to confirm); API `GET /api/admin/retention`, `POST /api/admin/retention/run`.
* Deletes: log entries older than the log age; traces (and hops) older than the trace age; alerts older than the alert age that are acknowledged and not linked to an incident; archived delivered files in `processed/`, `rejected/` and `duplicates/` older than the archive age; finished ingestion-job records older than the log age once their file is gone.
* Never deletes: the PII audit log, incidents, users, roles, configuration, and files in `failed/` (they wait for an operator).
* Every run is written to `security-audit.log` (`RETENTION_PURGE`). Node log counters are re-based automatically within 10 minutes.

**Before changing a period or the schedule:**
* **Shortening a period deletes on the next run, for good.** There is no preview and no undo; the nightly encrypted
  dump (§4) is the only way back. Lengthening a period restores nothing — what is gone is gone.
* **A new purge schedule applies from the run after next.** The purge already scheduled keeps the time it was given
  when the previous run finished, so a cron changed at 10:00 does not move tonight's 02:30 run.
* The Settings page asks for confirmation before saving a shortened period while retention is switched on.

---

## 7. Adding a node and the metrics agent

1. An administrator adds the node on the Servers page (name `^[a-z0-9][a-z0-9-]{2,63}$`, address, environment, type, log format) and its ingestion profile (§5.4).
2. The service creates `/var/lib/nib-monitor/watch/incoming/<node-name>/` with the configured permissions; set its group to the node's delivery account and arrange delivery per §5.1.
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

> **This release (V9):** `V9__settings_hidden_per_admin` adds the empty table behind the Settings page's
> **Hidden** view. No data changes and nothing moves: every administrator still sees the whole page, which now
> opens on **Common** with **All** beside it. Nothing to do, and nothing to tell the NOC beyond where the rest
> of the parameters are.
>
> **This release (V8):** *Online* and *History* now mean how the entry arrived, not which code path stored it, so
> `V8__log_online_from_live_window` re-classifies stored rows by the same rule (using each row's `created_at` as
> its arrival time). Rows already marked history keep it. After the upgrade the Logs page's *Online* mode shows
> what arrived as it happened, and anything back-filled moves to *History*: tell the NOC, because a saved view or
> habit that assumed *Online* meant "everything the watcher stored" will show fewer rows.
>
> **This release (V7):** the channel of a log line is now the channel its transaction came in through, not the
> channel of the node that wrote the line, so `V7__log_channel_from_trace` rewrites one row per stored transactional
> entry. On a large `logs` table it is the slow step of step 4 — upgrade in a maintenance window, and expect start-up
> to wait for it. Nothing is lost if it is interrupted: it is re-runnable and the next start carries on.
> Afterwards, check that the channel on each node profile (§5.4) names a way customers reach the bank; a node that
> only relays, such as the ESB, should have none.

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
| Upload "queue full" | Many large uploads waiting | Wait, or raise the upload queue depth in Settings → Ingestion (more workers needs `NIB_INGESTION_WORKERS` and a restart) |
| Slow Logs page | Search for a very common word, or undersized buffer pool | Narrow the search; size MySQL (§5.4) |
| E-mail never arrives | E-mail switched off in Settings → Alert e-mail, relay unreachable, STARTTLS refused | The alert shows the dispatch error; check the setting, the SMTP host variables and the firewall |
| One user locked out | More failed attempts than Settings → Sign-in allows, inside the lockout window | Staff page: **Unlock** on their row — the password is unchanged. The lock also lapses on its own, the lockout duration after the last failure |
| Nobody on one address can sign in | The per-address limit caught staff who share a gateway, or a spraying attempt | An administrator **who is already signed in** uses Staff → **Clear lockouts**; then raise *Failed sign-ins per address* in Settings. If no administrator holds a session, the lock must lapse — up to the lockout duration |
| A parameter is missing from Settings | The page opens on **Common**, or that administrator hid it | Switch to **All**; if it is not there either, open **Hidden** and press **Show**. Hiding is per administrator, so a colleague's page is unaffected and no value ever changed |
| `/actuator/health` DOWN right after a settings change | *Minimum free disk* was set above the space actually free, which marks ingestion unhealthy at once | Lower it in Settings → Ingestion; the page warns before saving such a value |
| Everyone signed out | `NIB_JWT_SECRET` changed, or service restarted with a new secret | Expected; sign in again |
| Client IP in the audit is `127.0.0.1` | `NIB_FORWARD_HEADERS_STRATEGY` not `native` | Set it and restart |
