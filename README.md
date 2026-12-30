# NiB Monitor — Log Monitoring and Transaction Correlation

Log monitoring, multi-hop transaction tracing and PII-protected investigation for **Nib International Bank**.
Version 1.0.0 — **pre-production, pending UAT sign-off** (see `docs/UAT_PLAN.md`).

| Document | For |
| :--- | :--- |
| `RAD.md` | Requirements, use cases UC-01…UC-06 and their implementation status |
| `SDD.md`, `ARCHITECTURE.md`, `TECHNICAL.md` | Design, architecture, data model and API |
| `UPDATED_USER_GUIDE.md` | Operators, auditors, support desk, administrators |
| `docs/GO_LIVE_RUNBOOK.md` | First installation and cut-over |
| `docs/OPERATIONS.md` | Day-2 operations: health, logs, backups, ingestion, upgrades |
| `docs/SECURITY_REVIEW.md` | Security checklist with the automated test behind each item |
| `docs/UAT_PLAN.md` | Persona walkthroughs and sign-off |

---

## Technology

- **Backend:** Java 21, Spring Boot 3.3, Spring Security (stateless JWT, permission-based RBAC), Spring Data JPA / Hibernate 6, Flyway, Spring Mail, Actuator, Caffeine
- **Database:** MySQL 8 (dev and production); H2 in MySQL mode for automated tests only
- **Frontend:** React 18, React Router, Vite, Tailwind CSS (Nib brown/gold design tokens, light and dark themes), Recharts, Axios
- **Packaging:** one executable JAR (the UI is built into it by `mvn package`), systemd on Linux; nginx TLS reverse proxy

## What it does

- **Ingestion (FR-1):** files delivered to watch folders (one sub-folder per node) are the production data source: stability checks, routing by folder or node file-name patterns (never a default node), link / size / binary / gzip-bomb checks, a database-backed job queue (≤ 1 job per node, retries, crash-safe resume at exact byte offsets), duplicates and grown re-deliveries stored once, and an **Ingestion** page with per-node status and retry. Strict per-node parsers for pipe-delimited (SuperApp NLog), bracketed XML/JSON (WSO2, EthSwitch) and structured text (T24), multi-line entries, secret redaction, noise filtering that never drops warnings or errors. Operators can also upload a file for a chosen node.
- **Transaction tracing (FR-2):** correlates the hops of each transaction (T24 FT references across WSO2, EthSwitch and T24) with hop and end-to-end latency from the log timestamps; the outcome comes from response codes and reject reasons, independent of arrival order, and stalled transactions become TIMED_OUT.
- **Log console (FR-3):** paging, node/level/mode filters, "business transactions only" (a transaction ID and a Nib 7000-series customer account, FR-3.2), full-text and identifier search.
- **PII protection (FR-4):** account and phone numbers masked in every response, export, alert, e-mail and log file; unmasking requires `PII_DECRYPT` and a written justification and is recorded in an append-only audit ledger (database triggers).
- **Export (FR-5):** server-side CSV (masked, formula-injection safe, audited).
- **Alerting & incidents (FR-6):** live log errors (one alert per node / service / level while open) and one summary per back-filled file; rules for error bursts, slow and timed-out transactions, degraded / offline / silent nodes, failed or rejected deliveries, stuck files and low disk; acknowledgement, honest e-mail dispatch, incident lifecycle with assignment and notes.
- **Servers (FR-7):** node registry, health, CPU/memory/disk pushed by `deploy/node-metrics-agent.sh`.
- **Operations assistant (FR-8):** a rule-based (not AI) assistant for transaction traces, alerts, incidents, statistics and ISO 8583 / ISO 20022 code explanations.
- **Administration:** users, roles and permissions; node ingestion profiles; data retention page; health probes.

---

## Running the application

### Local development (dev profile)

`mvn spring-boot:run` activates the `dev` profile automatically: local MySQL (`root/root` unless overridden), public development secrets, demo personas, simulation enabled, CORS for the Vite dev server, and the API documentation at `/docs` (OpenAPI JSON at `/v3/api-docs`; also available on UAT with `SPRING_PROFILES_ACTIVE=prod,uat`, never in production).

With `NIB_BOOTSTRAP_SEED_SAMPLE_LOGS=true` and an empty `logs` table, the sample telemetry in
`backend/src/main/resources/sample-logs/<node>/*.log` is laid out in the ingestion directory and ingested as
history: four nodes, 1 October 2026 plus a week of history (24–30 September) to try the Logs page's date range
on. They are files, so add a day or a node by adding a file — see the README in that folder.

```bash
# Terminal 1: backend on :8080
cd backend && mvn spring-boot:run

# Terminal 2 (optional): frontend with hot reload on :5174 (proxies /api to :8080)
cd frontend && npm install && npm run dev
```

### Build (single JAR)

```bash
cd backend
mvn clean verify     # tests + JaCoCo gate (>= 70 % line coverage of the service layer), report in target/site/jacoco
mvn clean package    # builds the React UI (frontend-maven-plugin, Node downloaded into target/node) into the JAR
```
`-Dfrontend.skip=true` builds without the UI; on an offline build server point `-Dfrontend.nodeDownloadRoot=` at an internal Node mirror and configure an npm registry mirror in `frontend/.npmrc`. Built UI assets are never committed.

### Production / on-prem

The JAR has **no default secrets**: it refuses to start when a secret is missing, malformed or a public development value, when demo seeding is enabled, or when Hibernate is allowed to change the schema. The deployment kit is in `deploy/` (systemd unit and environment template, MySQL account scripts, encrypted backup job, nginx TLS proxy, installer); the procedure is in `docs/GO_LIVE_RUNBOOK.md`.

```bash
sudo deploy/install.sh backend/target/nib-monitor-1.0.0.jar   # creates the service user, folders, unit files
sudoedit /etc/nib-monitor/nib-monitor.env                      # secrets and settings (mode 600)
sudo systemctl enable --now nib-monitor
```
On Windows Server, run the same JAR as a service with WinSW: `deploy/windows/nib-monitor.xml` (secrets as protected machine environment variables, never in the XML).

| Variable | Required | Notes |
| :--- | :--- | :--- |
| `SPRING_PROFILES_ACTIVE` | recommended | `prod` |
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | yes | Runtime account `nib_app`: data access only, never `root` (`deploy/mysql`) |
| `SERVER_ADDRESS` | recommended | `127.0.0.1`: clients come through the TLS reverse proxy (`deploy/nginx`) |
| `NIB_LOG_DIR` | recommended | `/var/log/nib-monitor`: `nib-monitor.log` (30 days) and `security-audit.log` (365 days) |
| `NIB_JWT_SECRET` | yes | `openssl rand -base64 64` (≥ 384 bits, HS384) |
| `NIB_AES_MASTER_KEY` | yes | `openssl rand -hex 32` (256-bit AES-GCM key) |
| `NIB_BOOTSTRAP_ADMIN_USERNAME` / `_PASSWORD` / `_EMAIL` | first start only | Creates the first administrator when no account exists; password change is forced at first login. Remove afterwards. |
| `NIB_FORWARD_HEADERS_STRATEGY` | behind a proxy | `native` so audit logs record the real client IP from the bank's reverse proxy |
| `NIB_CORS_ALLOWED_ORIGINS` | no | Empty = same-origin only (default) |
| `NIB_LOG_WATCHER_DIRS` | no | Comma-separated watch folders (default `./data/logs/watch/incoming`); one sub-folder per node, created automatically |
| `NIB_WATCHER_NODE_FOLDER_PERMISSIONS` | no | Permissions of new node folders (default `rwxrwx---`) |
| `NIB_INGESTION_WORKERS` | no | Files ingested in parallel, at most one per node (default 3); a fixed thread pool, so changing it needs a restart |
| `NIB_INGESTION_SPOOL_DIR` | no | Private working copies of uploaded files while they are ingested (default `./data/spool`); deleted when the job ends. Put it on an encrypted volume. |
| `NIB_TIME_ZONE` | no | Zone of stored timestamps (default: the server's zone); node time stamps are converted into it |
| `NIB_SIMULATION_ENABLED` | no | Synthetic test transactions; refused at start-up in production (allowed only with the `uat` profile) |
| `NIB_SMTP_HOST` / `NIB_SMTP_PORT` / `NIB_SMTP_USERNAME` / `NIB_SMTP_PASSWORD` | with e-mail | Bank SMTP relay (STARTTLS required by default). The password is stored AES-256-GCM encrypted at start-up; after that `NIB_SMTP_PASSWORD` can be removed from the env file (set it again only to rotate). Whether alerts are e-mailed, and to whom, is a setting — see below |
| `SPRING_FLYWAY_USER` / `SPRING_FLYWAY_PASSWORD` | recommended | Migration account `nib_migrator` (DDL + TRIGGER), used only for schema migrations at start-up |
| `NIB_FLYWAY_REPAIR` | one start only | `true` after a failed migration has been fixed: clears the failed entry and retries. Remove it again. |

### Settings: the parameters administrators change themselves

Everything operational is configured **in the application**, under **Administration → Settings** (ROLE_ADMIN), not in the environment file. A saved change applies to the next rule evaluation, request or ingestion chunk — no restart — and is written to the security audit log.

| Section | What it controls (defaults) |
| :--- | :--- |
| Alert rules | Rules on/off, live window 15 min, error burst > 5 per 60 s, slow transaction > 3500 ms, alert cooldown 15 min, node silence alert (off), stuck delivery 30 min |
| Alert e-mail | E-mail on/off (off), automatic CRITICAL dispatch (off), sender and recipients |
| Transactions & nodes | Transaction time-out 15 min (0 = never), node auto-recovery 30 min (0 = off) |
| Ingestion | Entries per transaction 500, upload queue 20, low-disk floor 2 GiB, line and entry limits, crashed-job grace period 10 min |
| Folder watcher | Stable scans 2, minimum stable time 5 s, folder depth 4, largest delivery 5 GiB, gzip ratio 200 |
| Logs & export | Exact count cap 10,000, search time-out 10 s, export limit 10,000 rows |
| Sign-in & sessions | 5 failures per account and 50 per address inside 15 min, 15 min lockout, 24 h session |
| Data retention | Off by default; logs 180 d, transactions 180 d, acknowledged alerts 365 d, archived deliveries 30 d, purge at 02:30 |

They are stored in `app_settings`, validated against a catalogue of ranges, and seeded on the first start from the `NIB_*` variable each one used to have — so an existing environment file is honoured once, and the database owns the value afterwards.

The page opens on **Common** — the seventeen parameters operations comes back to — with **All** beside it for the commissioning values. An administrator can also take individual parameters off their page with the eye beside each one and bring them back from **Hidden**; that is a view preference stored per administrator (`app_settings_hidden`), so it changes no value, nothing the monitor does, and no colleague's page.

**Node metrics agent.** `deploy/node-metrics-agent.sh` runs on each monitored Linux node (cron, every minute) and pushes CPU / memory / disk utilisation to the console. Give each node its own service account holding `SERVERS_MANAGE`; configuration lives in `/etc/nib-monitor/agent.env` (root-only).

Security behaviour in brief: every `/api/**` call needs a JWT and the matching permission; failed logins are rate-limited (5 per account / 15 min); passwords need 12+ characters with upper, lower, digit and symbol; customer PII is masked in every API response and only revealed through the audited unmask workflow (justification required, append-only `pii_audit_logs`, protected by MySQL triggers installed by migration V2).

### Database schema and upgrades (Flyway)

The schema is owned by versioned migrations in `backend/src/main/resources/db/migration/mysql`; Hibernate only *validates* it (`ddl-auto: validate`), so a mismatch stops the application at start-up instead of silently altering tables.

| Version | Content |
| :--- | :--- |
| `V1__baseline` | The schema as it existed before Flyway |
| `V1_1__upgrade_pre_flyway_schema` | Adds, only where missing, the columns introduced by later releases (no-op on new databases) |
| `V2__performance_ingestion_jobs_integrity` | PII-audit triggers, pooled key blocks for batched inserts, `ingestion_jobs`, query indexes, the `FULLTEXT` index for log search |
| `V3__ingestion_profiles_and_watcher_hardening` | Node ingestion profiles, response codes / reject reasons on transactions, watcher job states and counters (no change to `logs`) |
| `V4__ingestion_job_retries` | Operator retries of ingestion jobs |
| `V5__app_settings` | `app_settings`: the run-time configuration administrators edit under Settings (seeded on first start from the matching `NIB_*` variables) |
| `V6__log_channel_index` | Index behind the Logs page's channel filter (no change to stored data) |
| `V7__log_channel_from_trace` | Gives every stored log line its transaction's entry-point channel (and none to lines without a transaction) |
| `V8__log_online_from_live_window` | Re-classifies Online / History by how the entry arrived (live on arrival vs back-filled) |
| `V9__settings_hidden_per_admin` | `app_settings_hidden`: the parameters each administrator has taken off their own Settings page (empty on upgrade; no value or behaviour changes) |

* **New database:** all migrations run on first start.
* **Existing database (created by an earlier release):** on first start it is *baselined* at V1, then V1.1 and V2 run. Back up first (`mysqldump`); V2 rebuilds the `logs` table to add the full-text index, which takes about a minute per million rows.
* **Privileges:** migrations need `CREATE, ALTER, INDEX, DROP, TRIGGER` (use `SPRING_FLYWAY_USER`). At runtime the application account needs only `SELECT, INSERT, UPDATE, DELETE`; the V2 triggers reject `UPDATE`/`DELETE` on `pii_audit_logs` for it. `deploy/mysql/` has the account scripts.
* **Binary logging (MySQL default):** a non-SUPER account may only create the audit triggers with `SET PERSIST log_bin_trust_function_creators = 1;` (included in `deploy/mysql/01-*.sql`). Without it the first start stops with a message naming this fix; after applying it, start once with `NIB_FLYWAY_REPAIR=true`.
* **Adding a migration:** never edit an applied script; add `V<n>__description.sql` and its H2 mirror under `backend/src/test/resources/db/migration/h2` (enforced by `MigrationParityTest`).

### Ingestion, search and retention

* **Folder deliveries** follow the contract in [docs/OPERATIONS.md §5](docs/OPERATIONS.md#5-folder-deliveries-and-ingestion-jobs): closed files, one sub-folder per node. Every delivered file gets a job (also rejected and duplicate ones) and ends in `processed|failed|rejected|duplicates/<node>/`. The **Ingestion** page shows the state per node and retries failed files.
* **Uploads are asynchronous** and name their node. `POST /api/logs/upload` stores a private copy, returns `202` with a job id; progress is at `GET /api/ingestion/jobs/{id}`. The same content is never ingested twice for a node (`409 DUPLICATE_FILE`, SHA-256 of the content).
* **Exactly-once, crash-safe.** Entries are written in chunks of 500 in one transaction together with the job's resume point (the exact byte offset after the last complete entry). After a crash or restart, unfinished jobs continue there.
* **Search** (Logs page *Search in*): words use the MySQL full-text index over message and service name (word prefixes); an ID with digits matches a transaction-ID prefix or an exact account/phone. Look-ups by a customer identifier are written to the security audit log. Totals above 10,000 are shown as "10,000+".
* **Retention** is opt-in: an administrator switches it on and sets the periods under **Administration → Settings → Data retention**, then reviews the policy and runs a purge on **Administration → Data retention** (`GET/POST /api/admin/retention[/run]`); every run is audited.

**MySQL sizing.** Give InnoDB enough memory to keep the hot indexes cached: `innodb_buffer_pool_size` ≥ 2 GB per million stored log lines (the default 128 MB is far too small), keep `innodb_flush_log_at_trx_commit=1` for durability, and use `utf8mb4`.

### Health and logs

* `GET /actuator/health` (public) returns only `UP`/`DOWN`; an administrator's token adds the components `db`, `diskSpace`, `logWatcher`, `ingestion`. `/actuator/health/liveness`, `/actuator/health/readiness` and `/actuator/info` are public; every other actuator endpoint is closed.
* Log files rotate daily or at 50 MB; every line passes a masking converter so customer phone and account numbers never reach a log file. Security events (logins, password changes, unmasking, exports, uploads, admin changes, purges) also go to `security-audit.log`.

---

## Automated tests

```bash
cd backend && mvn clean test     # in-memory H2 (MySQL mode) built by the Flyway H2 mirror; never touches the real database
cd frontend && npm test && npm run lint
```

MySQL-only checks (FULLTEXT search, triggers, batching, migrations) and the load test run against a **scratch** schema of your choice — they delete telemetry rows in it:

```bash
cd backend
NIB_IT_MYSQL_URL='jdbc:mysql://localhost:3306/nib_it?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC' \
  mvn test -Dtest=MySqlCompatibilityTest
NIB_LOADTEST_MYSQL_URL='jdbc:mysql://localhost:3306/nib_load?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC' \
  NIB_LOADTEST_LINES=1000000 mvn test -Dtest=IngestionLoadTest   # report: backend/target/load-test-report.md
```
(`NIB_IT_MYSQL_USER` / `NIB_IT_MYSQL_PASSWORD` default to `root` / `root`.)

The backend suite covers parsers, ingestion (chunking, crash resume, concurrency), correlation and latency, alert rules, every `/api` endpoint's authentication and authorisation (`EndpointInventoryTest`), a PII-leak crawl of the whole read API (`PiiLeakCrawlTest`), the RAD use cases UC-01…UC-06 per persona (`UseCaseAcceptanceTest`), migrations, retention, health endpoints and log masking. The frontend suite covers the pages, permission gating, dialogs, accessibility (axe), polling and error states.

### Measured performance (1,000,000 log lines, MySQL 8.0, `IngestionLoadTest`)

| | Result |
| :--- | :--- |
| Ingestion | 1,000,000 lines (952,380 stored, 47,620 noise filtered) in 1,013 s ≈ 990 lines/s on a laptop MySQL with the default 128 MB buffer pool (2,400 lines/s at 100k lines, when indexes fit in memory). Peak JVM heap 214 MB. |
| `/api/logs` pages and filters | p95 6–36 ms (newest page 36 ms, page 200 36 ms, by node 25 ms, ERROR level 17 ms) |
| Identifier search | transaction prefix p95 10 ms, exact account p95 6 ms |
| Full-text search | rare word p95 126 ms; a word in ~25 % of all lines p95 2.8 s (all matches must be sorted by time; searches running longer than 10 s are stopped with `422 SEARCH_TOO_BROAD`) |
| Dashboard aggregates | 0.1–0.6 s uncached; served from a 5-second shared cache (one computation per interval for all viewers) |

With a production-sized buffer pool these figures improve; re-run the load test on the target hardware during UAT.
