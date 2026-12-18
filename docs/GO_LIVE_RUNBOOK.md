# Go-Live Runbook — NiB Monitor 1.0.0

Audience: bank IT (Linux, DBA, network/PKI), the application owner and the change manager.
Target: one on-prem Linux server running the application behind nginx, and a MySQL 8 server.
Rule: nothing in this runbook uses a default, demo or published credential. Every secret is generated for this installation.

Status of the system at the start of this runbook: pre-production, pending UAT sign-off ([UAT_PLAN.md](UAT_PLAN.md)) and security review ([SECURITY_REVIEW.md](SECURITY_REVIEW.md)). Do not go live before both are signed.

---

## 1. T-minus checklist

### 1.1 Approvals (T-10 days)
| # | Item | Owner | Done |
| :--- | :--- | :--- | :---: |
| 1 | UAT signed by every persona ([UAT_PLAN.md](UAT_PLAN.md) §6) | Business owner | [ ] |
| 2 | Security review completed, findings closed or accepted ([SECURITY_REVIEW.md](SECURITY_REVIEW.md)) | Information security | [ ] |
| 3 | FR-3.2 account rule (12-digit 7000-series) confirmed in UAT | Business owner | [ ] |
| 4 | Retention periods decided (logs, traces, alerts, archived deliveries) or retention left disabled | Compliance | [ ] |
| 4a | **T24 parser signed off on a real, anonymised T24 log sample** (no production T24 sample was available during development): the format check (`RealSampleFormatCheckTest`) reports no skipped entries for the sample and the transaction references and levels are recognised | Application owner, T24 team | [ ] |
| 4b | Each node's time zone confirmed (or confirmed to log with an offset) and entered in its ingestion profile | Node owners | [ ] |
| 4c | Credentials found in source logs during analysis (WSO2 and SuperApp logs contain credential-like values, see SECURITY_REVIEW F-1) rotated by their owners; those systems stop logging secrets | System owners, information security | [ ] |
| 4d | Real production log samples used for analysis removed from developer workstations (or kept only on an encrypted, access-controlled volume) | Development lead | [ ] |
| 5 | Change request approved, maintenance window booked | Change manager | [ ] |

### 1.2 Release build (T-5 days)
On the build server, from the release tag:

```bash
cd backend
mvn clean verify                 # all tests + coverage gate must pass
mvn clean package                # builds the UI and the JAR (add -Dfrontend.nodeDownloadRoot=<mirror> on offline build servers)
sha256sum target/nib-monitor-1.0.0.jar > nib-monitor-1.0.0.jar.sha256
```

Run the MySQL suites against a scratch schema on the production-like database server and attach the results to the change record:

```bash
NIB_IT_MYSQL_URL='jdbc:mysql://<db-host>:3306/nib_it?createDatabaseIfNotExist=true&sslMode=REQUIRED&serverTimezone=UTC' \
NIB_IT_MYSQL_USER=<scratch-admin> NIB_IT_MYSQL_PASSWORD=<...> mvn test -Dtest=MySqlCompatibilityTest
NIB_LOADTEST_MYSQL_URL='jdbc:mysql://<db-host>:3306/nib_load?createDatabaseIfNotExist=true&sslMode=REQUIRED&serverTimezone=UTC' \
NIB_IT_MYSQL_USER=<scratch-admin> NIB_IT_MYSQL_PASSWORD=<...> NIB_LOADTEST_LINES=1000000 mvn test -Dtest=IngestionLoadTest
```
Drop the scratch schemas afterwards.

### 1.3 Infrastructure (T-5 days)
| # | Item | Done |
| :--- | :--- | :---: |
| 1 | Application server: Linux x86-64, 4 vCPU, 8 GB RAM, 50 GB disk (`/var/lib/nib-monitor`, `/var/log/nib-monitor`, `/var/backups/nib-monitor`), Java 21 runtime, nginx | [ ] |
| 2 | MySQL 8.0 server: `innodb_buffer_pool_size` ≥ 2 GB per million stored log lines (at least 4 GB), `innodb_flush_log_at_trx_commit=1`, `utf8mb4`, TLS enabled, disk encryption | [ ] |
| 3 | Time synchronised (NTP) on the application server, the database and all monitored nodes (latency is computed from log timestamps) | [ ] |
| 4 | Firewall: inbound 443 to the application server from operator networks; 3306 from the application server to MySQL; port 8080 not reachable from the network (the application listens on 127.0.0.1) | [ ] |
| 5 | Log delivery per [OPERATIONS.md §5.1](OPERATIONS.md#51-delivery-contract-agree-it-with-each-nodes-owner): each node's delivery account writes only into `/var/lib/nib-monitor/watch/incoming/<node-name>/` (SFTP/rsync/share), closed files or `*.part` + rename; folder group = the delivery account's group (folders are created by the service with `rwxrwx---`) | [ ] |
| 5a | Disk for archives: daily delivery volume × the archive age (Settings → Data retention) plus 2 GiB headroom (the low-disk floor, Settings → Ingestion) | [ ] |
| 6 | SMTP relay reachable on 587 with STARTTLS (only if e-mail alerts are enabled) | [ ] |

### 1.4 DNS and TLS (T-3 days)
| # | Item | Done |
| :--- | :--- | :---: |
| 1 | DNS name, e.g. `monitor.nibbank.et`, pointing to the application server | [ ] |
| 2 | Certificate from the bank PKI (full chain) at `/etc/nginx/tls/nib-monitor.crt`, key at `/etc/nginx/tls/nib-monitor.key` (mode 600) | [ ] |
| 3 | `deploy/nginx/nib-monitor.conf` installed with the real `server_name`; `nginx -t` passes | [ ] |

### 1.5 Database accounts (T-2 days, DBA)
1. Generate three passwords: `openssl rand -base64 24` (one each for `nib_migrator`, `nib_app`, `nib_backup`).
2. Edit `deploy/mysql/01-create-schema-and-accounts.sql`: replace the host pattern `10.10.%` with the application server address and the placeholder passwords. Run it as a MySQL administrator. It creates the schema and three accounts:
   * `nib_migrator` — DDL and DML on the schema, used only for Flyway migrations at start-up;
   * `nib_app` — SELECT, INSERT, UPDATE, DELETE on the schema (no DDL, no TRIGGER privilege). `UPDATE`/`DELETE` on `pii_audit_logs` is blocked by the V2 triggers, which `nib_app` cannot drop;
   * `nib_backup`@localhost — SELECT, SHOW VIEW, TRIGGER, EVENT for the nightly dump.
3. Binary logging (on by default in MySQL 8): the script runs `SET PERSIST log_bin_trust_function_creators = 1;`, which V2 needs to create the audit triggers without SUPER. If the DBA prefers to leave it off, the first start stops with a message naming this setting; set it, then start once with `NIB_FLYWAY_REPAIR=true` (the failed V2 entry is cleared and V2 re-runs — the triggers are its first statements, so nothing else was applied). Remove `NIB_FLYWAY_REPAIR` afterwards.
4. Optional hardening after the first start: step 2.3 (`02-grant-runtime-privileges.sql`).

### 1.6 Secrets and configuration (T-1 day)
Generate on the application server, as root, and never send them by e-mail or chat:

```bash
openssl rand -base64 64        # NIB_JWT_SECRET        (≥ 48 bytes, HS384)
openssl rand -hex 32           # NIB_AES_MASTER_KEY    (256-bit, 64 hex characters)
openssl rand -base64 18        # temporary bootstrap administrator password (then add a symbol if missing)
openssl rand -base64 48 > /etc/nib-monitor/backup.key && chmod 600 /etc/nib-monitor/backup.key
```

Install the application files:

```bash
sha256sum -c nib-monitor-1.0.0.jar.sha256
sudo ./deploy/install.sh /path/to/nib-monitor-1.0.0.jar
```

`install.sh` creates the `nibmon` user, the directories, the systemd units and, on the first run only, `/etc/nib-monitor/nib-monitor.env` from the template (root:root, mode 600). Fill it in:

| Variable | Value |
| :--- | :--- |
| `SPRING_PROFILES_ACTIVE` | `prod` |
| `SERVER_ADDRESS` / `SERVER_PORT` | `127.0.0.1` / `8080` (clients come through nginx only) |
| `SPRING_DATASOURCE_URL` | `jdbc:mysql://<db-host>:3306/niB_mOnitor?sslMode=REQUIRED&serverTimezone=UTC` |
| `SPRING_DATASOURCE_USERNAME` / `_PASSWORD` | `nib_app` / its password |
| `SPRING_FLYWAY_USER` / `SPRING_FLYWAY_PASSWORD` | `nib_migrator` / its password |
| `NIB_JWT_SECRET`, `NIB_AES_MASTER_KEY` | generated above |
| `NIB_BOOTSTRAP_ADMIN_USERNAME` / `_PASSWORD` / `_EMAIL` | first administrator (named person, not "admin") |
| `NIB_FORWARD_HEADERS_STRATEGY` | `native` (audit records the client IP sent by nginx) |
| `NIB_LOG_DIR` | `/var/log/nib-monitor` |
| `NIB_INGESTION_SPOOL_DIR` | `/var/lib/nib-monitor/spool` |
| `NIB_LOG_WATCHER_DIRS` | `/var/lib/nib-monitor/watch/incoming` |
| `NIB_SMTP_HOST` / `_PORT` / `_USERNAME` / `_PASSWORD` | only if e-mail alerts are used (whether to send, and to whom, is set under Settings → Alert e-mail after go-live) |
| `NIB_SIMULATION_ENABLED` | `false` |
| `NIB_CORS_ALLOWED_ORIGINS` | empty |

Backup configuration (all root:root, mode 600):
* `/etc/nib-monitor/backup.env` — `BACKUP_DIR=/var/backups/nib-monitor`, `DB_NAME=niB_mOnitor`, `MYSQL_DEFAULTS_FILE=/etc/nib-monitor/backup.my.cnf`, `KEY_FILE=/etc/nib-monitor/backup.key`, `RETENTION_DAYS=14`
* `/etc/nib-monitor/backup.my.cnf` — `[client]` `user=nib_backup`, `password=…`, `host=…`
* `/etc/nib-monitor/backup.key` — generated above; put a copy in the bank's key escrow.

---

## 2. Go-live day

### 2.1 Pre-flight (T-0, start of window)
| # | Check | Done |
| :--- | :--- | :---: |
| 1 | Database backup taken if upgrading an existing installation (`mysqldump`) | [ ] |
| 2 | `nginx -t` OK; certificate valid | [ ] |
| 3 | Env file complete; no empty secret; mode 600 | [ ] |

### 2.2 First start
```bash
sudo systemctl enable --now nib-monitor
sudo journalctl -u nib-monitor -f
```
Expected in the log: Flyway applies `1`, `1.1` and `2` as `nib_migrator` (or, on a database created by an earlier release, *baselined at version 1* followed by `1.1` and `2`), Hibernate validates the schema, the roles and the bootstrap administrator are created, and `Started NibMonitorApplication` appears with no `ERROR`.

### 2.3 Optional: table-level privileges for `nib_app` (DBA)
`deploy/mysql/02-grant-runtime-privileges.sql` replaces `nib_app`'s schema-level grant with table-level grants, so that the audit ledger is append-only at the privilege level too (SELECT and INSERT only on `pii_audit_logs`), in addition to the triggers.
1. Edit the host pattern, run the script after the first start, and check with `SHOW GRANTS FOR 'nib_app'@'<host>';`.
2. `sudo systemctl restart nib-monitor` and confirm a clean start.
3. Trade-off: a release that adds a table needs this script re-run (with the new table) **before** that release is started. Record the decision in the security review (item 4.3).

### 2.4 Bootstrap administrator
1. Browse to `https://monitor.nibbank.et`, sign in with the bootstrap account, and set a new password when forced.
2. **Remove** `NIB_BOOTSTRAP_ADMIN_PASSWORD` (and the other two bootstrap lines) from the env file, then `sudo systemctl restart nib-monitor`.
3. Users & Roles: create named accounts for every operator, auditor, support agent and a second administrator. Each must change the temporary password at first sign-in.
4. Create one account per monitored node for the metrics agent (a role with `SERVERS_MANAGE` only), and install `deploy/node-metrics-agent.sh` on each node (see [OPERATIONS.md](OPERATIONS.md#7-adding-a-node-and-the-metrics-agent)).
5. Check that no account from development or testing exists (for example `tiruwork`, `emeliya`, `hilwa`, `taye`, `admin`). Delete any that do. The application forces a password change on any account still using a previously published password, but such accounts must not exist in production at all.

### 2.5 Backups
```bash
sudo systemctl enable --now nib-monitor-backup.timer
sudo systemctl start nib-monitor-backup.service      # first backup now
ls -l /var/backups/nib-monitor/
```
Do one test restore into a scratch schema ([OPERATIONS.md](OPERATIONS.md#42-restore-procedure)) before closing the change.

### 2.6 Smoke tests
| # | Test | Expected | Done |
| :--- | :--- | :--- | :---: |
| 1 | `curl -s https://monitor.nibbank.et/actuator/health` | `{"status":"UP"}` | [ ] |
| 2 | `curl -s -o /dev/null -w '%{http_code}' https://monitor.nibbank.et/actuator/env` | `404` | [ ] |
| 3 | `curl -s -o /dev/null -w '%{http_code}' https://monitor.nibbank.et/api/logs` | `401` | [ ] |
| 4 | `curl -sI http://monitor.nibbank.et/` | `301` to HTTPS | [ ] |
| 5 | `curl -sI https://monitor.nibbank.et/` | headers include `Strict-Transport-Security`, `Content-Security-Policy`, `X-Frame-Options: DENY` | [ ] |
| 6 | Health details as an administrator: obtain a token with `POST /api/auth/login`, then `curl -s -H "Authorization: Bearer <token>" https://monitor.nibbank.et/actuator/health` | components `db`, `diskSpace`, `logWatcher`, `ingestion` all UP | [ ] |
| 7 | Copy a small real log file into `watch/incoming/<node>/` (as the node's delivery account) | Within seconds it moves to `processed/<node>/`; entries appear on the Logs page with masked PII; the *Ingestion* page shows the delivery for that node; *skipped* is 0 or explained | [ ] |
| 7a | Copy a file of another node's format into the same folder | Job *Rejected* (`FORMAT_MISMATCH`), file in `rejected/<node>/`, nothing stored | [ ] |
| 8 | Operator uploads a log file for a node | Job completes; same file again → "already ingested" | [ ] |
| 9 | Auditor unmasks one line with a justification | Value shown once; entry on the PII audit log page | [ ] |
| 10 | Operator exports CSV | File downloads; account and phone numbers are masked | [ ] |
| 11 | E-mail an alert (if enabled) | Received by the operations mailbox | [ ] |
| 12 | `sudo ls -l /var/log/nib-monitor/` | `nib-monitor.log` and `security-audit.log` present; grep shows no full account or phone numbers | [ ] |
| 13 | Simulate live button is absent | `NIB_SIMULATION_ENABLED=false` | [ ] |

### 2.7 Secret rotation and clean-up (end of window)
| # | Item | Done |
| :--- | :--- | :---: |
| 1 | All secrets used during UAT or on test systems differ from production (JWT, AES key, DB passwords, SMTP) | [ ] |
| 2 | Bootstrap password removed from the env file (2.4) | [ ] |
| 3 | `log_bin_trust_function_creators` decision recorded (it can be switched off after the first start; switch it on again before an upgrade whose migrations create triggers) | [ ] |
| 3a | Decision on the optional table-level grants (2.3) recorded | [ ] |
| 4 | Generated passwords stored in the bank's password vault; working copies destroyed | [ ] |
| 5 | Shell history on the server does not contain secrets (`history -c`, or secrets typed only into the editor) | [ ] |

Changing `NIB_JWT_SECRET` signs everyone out. Changing `NIB_AES_MASTER_KEY` makes the stored SMTP password unreadable until `NIB_SMTP_PASSWORD` is supplied again; it re-encrypts it at start-up.

---

## 3. Rollback

| Situation | Action |
| :--- | :--- |
| New installation fails before use | `systemctl disable --now nib-monitor`; drop and recreate the schema; fix and restart from 2.2. |
| Upgrade of an existing installation fails during migration | Stop the service; restore the pre-change `mysqldump` into the schema; reinstall the previous JAR (`/opt/nib-monitor/nib-monitor.jar.<timestamp>.previous`); start. Flyway migrations are not reversible in place, so always restore the database together with the old JAR. |
| Application runs but a blocking defect is found | Stop the service (monitoring stops; the nodes keep their own logs). Files left in `watch/incoming` and `processing` are picked up after the fix without loss or duplication. Rolling back to a release before V3: see [OPERATIONS.md §5.9](OPERATIONS.md#59-troubleshooting-deliveries) (job states to reset first). |

Decision maker for rollback: the change manager, with the application owner.

---

## 4. After go-live

| When | Check |
| :--- | :--- |
| Day 1, hourly | `/actuator/health` UP; *Ingestion* page: every node delivering, no FAILED or REJECTED jobs (or explained), no silent nodes; no `ERROR` in `nib-monitor.log` |
| Day 1–3 | Set each node's *expected delivery interval* from the observed cadence; review *skipped* and *dated in the future* counters per node |
| Day 1–7, daily | Backup file created and size plausible; alert volumes reasonable (tune the thresholds under Settings → Alert rules if noisy — no restart); disk usage of `/var/lib` and `/var/log` |
| Week 1 | Review `security-audit.log`: logins, lockouts, unmask events, exports |
| Week 2 | Restore test from a production backup into a scratch schema |
| Monthly | Access review of all accounts and roles; review of the PII audit log by compliance |

---

## 5. Contacts

| Role | Name | Phone | E-mail |
| :--- | :--- | :--- | :--- |
| Application owner | | | |
| Change manager | | | |
| Linux administrator | | | |
| DBA | | | |
| Network / PKI | | | |
| Information security | | | |
| Developer on call | | | |
