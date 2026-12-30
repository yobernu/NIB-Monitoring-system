# Technical Reference
## NiB Monitor — Log Monitoring & Transaction Correlation System

| Property | Value |
| :--- | :--- |
| System version | 1.0.0 |
| Status | Pre-production — pending UAT sign-off |
| Audience | Developers, DBAs, integration and support engineers |
| Scope | Stack, schema, ingestion and correlation algorithms, REST API, configuration, build |

Design rationale is in [ARCHITECTURE.md](ARCHITECTURE.md); component design in [SDD.md](SDD.md); operations in [docs/OPERATIONS.md](docs/OPERATIONS.md).

---

## 1. Technology stack

| Layer | Technology | Version |
| :--- | :--- | :--- |
| Runtime | Java (OpenJDK) | 21 |
| Framework | Spring Boot (Web, Security, Data JPA, Validation, Mail, Cache, Actuator) | 3.3.4 |
| Security | Spring Security / JJWT (HS384) / BCrypt cost 12 | 6.3.3 / 0.12.6 |
| Persistence | Hibernate ORM / HikariCP | 6.5.3 / Boot-managed |
| Schema migrations | Flyway (`flyway-core`, `flyway-mysql`) | 10.10.0 |
| Database | MySQL (InnoDB, utf8mb4) | 8.0 |
| Cache | Caffeine via Spring Cache | 3.1.8 |
| Tests (backend) | JUnit 5, Spring Boot Test, MockMvc, H2 2.2 (MySQL mode), Awaitility, JaCoCo | |
| UI | React, React Router, Vite, Tailwind CSS, Recharts, Axios, Lucide icons | 18.3 / 6.28 / 5.4 / 3.4 / 2.13 / 1.7 |
| Tests (frontend) | Vitest, Testing Library, jsdom, ESLint 9 | 2.1 |

---

## 2. Repository layout

```
backend/
  src/main/java/com/nibbank/monitor/
    config/        security, cache, start-up provisioning, production safety checks
    controller/    REST controllers and DTOs
    entity/        JPA entities
    repository/    Spring Data repositories (+ LogEntryRepositoryImpl: capped paging)
    persistence/   LogSearch (search planner), FullTextFunctionContributor
    security/      JWT filter/provider, login throttling, password policy
    service/       ingestion, correlation, alerting, statistics, retention, assistant
    service/ingestion/  chunk writer, ingestion jobs
    service/parser/     log format parsers
  src/main/resources/
    application.yml, application-dev.yml, application-prod.yml
    db/migration/mysql/   Flyway migrations (production)
    sample-logs/<node>/*.log   Demo telemetry as files (development seeding; see its README)
  src/test/resources/db/migration/h2/   H2 mirror of every migration (tests)
frontend/src/
  api/ auth/ layout/ pages/ components/ hooks/ state/ theme/
deploy/   systemd, MySQL, backup, nginx, install script, node metrics agent
docs/     UAT plan, security review, go-live runbook, operations
```

---

## 3. Database schema

The schema is owned by Flyway; Hibernate runs with `ddl-auto: validate` and refuses to start when entities and tables disagree.

| Migration | Purpose |
| :--- | :--- |
| `V1__baseline.sql` | Schema as created before Flyway (13 tables) |
| `V1_1__upgrade_pre_flyway_schema.sql` | Adds, only if missing, columns introduced after the first release (alerts `rule_key`, `incident_id`; servers metrics; users password/session columns, `deleted_at`) |
| `V2__performance_ingestion_jobs_integrity.sql` | PII audit triggers, `id_generators`, `ingestion_jobs`, query indexes, FULLTEXT index |
| `V3__ingestion_profiles_and_watcher_hardening.sql` | Node ingestion profiles and status source; response code / reject reason / `updated_at` on traces, response code on hops; watcher job states, reasons, retries, append detection, archive paths and counters (no DDL on `logs`) |
| `V4__ingestion_job_retries.sql` | `retry_of_job_id` and indexes for job relations |
| `V5__app_settings.sql` | `app_settings`, the run-time configuration behind the Settings page |
| `V6__log_channel_index.sql` | `idx_log_channel_ts` on `logs (channel, timestamp)` for the Logs channel filter |
| `V7__log_channel_from_trace.sql` | Backfills `logs.channel` with the transaction's entry-point channel and clears it on non-transactional lines (one row per stored transactional entry — the slow step of the upgrade) |
| `V8__log_online_from_live_window.sql` | Re-classifies `logs.is_online` by the live-window rule, using `created_at` as the arrival time; rows already history keep it |
| `V9__settings_hidden_per_admin.sql` | `app_settings_hidden`, the parameters each administrator has taken off their own Settings page (no data change; every administrator sees the whole page until they hide something) |

Databases that pre-date Flyway are baselined at V1 (`baseline-on-migrate`) and receive V1.1 and V2. Every MySQL migration has a same-named H2 mirror (`MigrationParityTest`).

### 3.1 Tables

**`logs`** — one parsed log line

| Column | Type | Notes |
| :--- | :--- | :--- |
| `id` | bigint PK | Assigned from pooled blocks (`id_generators`), not AUTO_INCREMENT in practice |
| `timestamp` | datetime(6) | Event time from the entry, converted from the node's time zone (an entry without a readable time stamp is not stored) |
| `log_level` | enum INFO/WARN/ERROR/CRITICAL | |
| `server_name`, `server_ip`, `service_name` | varchar | Node attribution |
| `transaction_id` | varchar(100) | Correlation key |
| `phone_number`, `account_number`, `creditor_account`, `debtor_name`, `creditor_name` | varchar | Customer data — stored in clear for audited unmasking, masked in every response |
| `sender_bank`, `receiver_bank`, `ips_message_id`, `execution_status`, `remarks`, `amount` (decimal 18,2), `currency`, `channel`, `response_code`, `hop_sequence` | | Parsed business fields |
| `message`, `exception_details`, `raw_log` | TEXT | Clipped to 16,000 characters |
| `is_online` | bit | How the entry arrived: live (true) when it was no older than the *Live window* plus the node's expected delivery interval when its file arrived, history (false) when it was already old, came from a node's `history/` folder, or is sample data. Decided per entry in `IngestionChunkWriter`, and the same judgement decides whether it alerts |
| `created_at` | datetime(6) | Insert time |

Indexes: `idx_log_ts_level_server (timestamp, log_level, server_name)`, `idx_log_server_ts`, `idx_log_level_ts`, `idx_log_online_level_ts (is_online, log_level, timestamp)`, `idx_log_tx_id`, `idx_log_account`, `idx_log_phone`, FULLTEXT `ft_logs_message_service (message, service_name)` built without a stopword list.

**`transaction_traces`** — one per transaction ID (unique `idx_tx_trace_id`, case-insensitive): channel, accounts, names, banks, IPS message ID, execution status, amount, currency (as logged, never assumed), `status` (IN_PROGRESS / SUCCESS / FAILED / TIMED_OUT), `response_code`, `reject_reason`, `start_time`, `end_time`, `total_latency_ms`, `hop_count`, `failure_reason`, `updated_at` (arrival of the latest evidence). Indexes `idx_tx_trace_status_start`, `idx_tx_trace_status_updated`.

**`transaction_hops`** — FK `trace_id`; `hop_order` (chronological rank), `server_name`, `service_name`, `status` (SUCCESS / FAILED / PENDING), `response_code`, `request_timestamp` (first entry), `response_timestamp` (last entry), `latency_ms`, `log_entry_id`, `error_message`.

**`alerts`** — `title`, `description` (masked), `severity` (LOW/MEDIUM/HIGH/CRITICAL), `server_name`, `service_name`, `transaction_id`, `log_entry_id`, `acknowledged`, `acknowledged_by`, `acknowledged_at`, `email_dispatched`, `dispatch_error`, `rule_key` (`LOG:<node>:<service>:<level>`, `BACKFILL:<job>`, `BURST:<node>`, `LATENCY:<txId>`, `NODE_STATUS:<node>`, `SILENCE:<node>`, `TIMEOUT:<node>`, `INGESTION_FAILED:<node>`, `INGESTION_REJECTED:<node\|_unrouted>`, `STUCK_FILE:<node>`, `DISK_LOW:<area>`), `incident_id`, `created_at`.

**`incidents`** — `title`, `server_name`, `service_name`, `severity`, `status` (OPEN/INVESTIGATING/RESOLVED/CLOSED), `summary`, `occurrence_count`, `alert_id`, `transaction_id`, `investigation_notes`, `assigned_to`, `resolved_by`, `first_seen_at`, `last_seen_at`, `created_at`, `updated_at`, `resolved_at`.

**`servers`** — `name` (unique), `display_name`, `ip_address`, `environment` (PRODUCTION/DR/UAT/TEST), `status` (ONLINE/DEGRADED/OFFLINE), `server_type`, `log_format`, `description`, `last_heartbeat` (arrival of the last chunk), `total_log_count`, `error_log_count`, `cpu_percent`, `memory_percent`, `disk_percent`, `metrics_updated_at`, `created_at`, `updated_at`; ingestion profile `pipeline_order`, `terminal_hop`, `channel`, `file_name_patterns` (≤ 5 globs), `time_zone`, `min_level` (INFO/WARN), `expected_interval_minutes`; `last_file_received_at`, `last_live_critical_at`, `status_source` (AUTO/MANUAL).

**`users`** — `username` (unique), `password` (BCrypt), `full_name`, `email`, `department`, `enabled`, `password_change_required`, `credentials_updated_at` (token revocation stamp), `last_login_at`, `deleted_at` (soft delete), `created_at`. **`roles`**, **`permissions`**, **`user_roles`**, **`role_permissions`** implement RBAC.

**`pii_audit_logs`** — `operator_username`, `action`, `record_id`, `resource_type`, `masked_data`, `justification`, `client_ip`, `timestamp`. MySQL triggers `trg_pii_audit_no_update` and `trg_pii_audit_no_delete` reject changes (`SQLSTATE 45000`).

**`system_configs`** — `config_key` (unique), `encrypted_value` (AES-256-GCM), `description`, `is_secret`, `updated_by`, `updated_at`.

**`app_settings`** (V5) — `setting_key` (unique, ≤ 120), `setting_value` (text, ≤ 500), `updated_by`, `updated_at`. The run-time configuration an administrator edits under **Settings**: alert thresholds, ingestion and watcher limits, log query bounds, sign-in lockout, session length and the retention policy. One row per key of `settings/SettingsCatalog`; nothing secret goes here (secrets stay encrypted in `system_configs`).

**`app_settings_hidden`** (V9) — `username`, `setting_key`, `hidden_at`, unique on (`username`, `setting_key`). One row per parameter one administrator has taken off their own Settings page. A view preference only: the value is untouched, the services that read it are unaffected, and nobody else's page changes. `username` is text, not a foreign key — accounts are deleted softly, so there is nothing to cascade, and a row left by an account that is gone hides nothing from anyone.

**`ingestion_jobs`** — `source` (UPLOAD/WATCHER), `status` (CLAIMING/QUEUED/RUNNING/RETRYING/COMPLETED/FAILED/REJECTED/DUPLICATE), `reason_code`, `file_name` (display only), `server_name` (null for unattributed files), `log_format`, `is_online`, `checksum_sha256` (content SHA-256), `spool_path` / `archive_path` (server paths, never exposed), `source_path` (relative to the watch folder), `total_bytes`, `processed_bytes` (exact byte offset of the last committed entry boundary), `lines_read`, `start_offset`, `prefix_length` / `prefix_sha256` (append detection), `ingested_count`, `filtered_count`, `skipped_count`, `redacted_count`, `future_dated_count`, `historical_error_count`, `attempts`, `next_retry_at`, `duplicate_of_job_id`, `extends_job_id`, `retry_of_job_id`, `error_message`, `created_by`, `created_at`, `started_at`, `finished_at`, `updated_at`.

**`id_generators`** — `gen_name`, `next_val`: pooled key blocks of 500 for `logs`, `transaction_traces`, `transaction_hops`, `alerts` (`entity/IdBlocks.java`). Seeds are placed at least 1,001 above the existing maximum key.

---

## 4. Ingestion

### 4.1 Parsers (`service/parser`)

| Format | Parser | Entry shape |
| :--- | :--- | :--- |
| `PIPE_DELIMITED` | `PipeDelimitedParser` | NLog `TIME \| EVENT_ID \| LEVEL \| LOGGER \| MESSAGE`, or NiB `TIME \| LEVEL \| SERVER \| SERVICE [\| TX \| PHONE \| ACCOUNT \| AMOUNT \| MESSAGE [\| EXCEPTION]]` |
| `XML_BRACKETED` | `XmlBracketedParser` | WSO2 Carbon `[TIME]  LEVEL {logger} - message`, or `[TIME] [LEVEL] [SERVER] [SERVICE] body`; XML / JSON payloads (HTML-escaped or pretty-printed) on the following lines |
| `STRUCTURED_TEXT` (`STANDARD` = alias) | `T24LogParser` | `TIME [LEVEL]? [thread]? host? Component(: \| - )message`; a missing level is INFO |

* An entry starts with a time stamp at the beginning of a line; following lines belong to it (`LogEntryAssembler`).
* `LogParserRegistry.forFormat` returns the node's parser only — no fallback to another format.
* The server written in a line is ignored: the file's node is authoritative (server, IP, channel from the profile).
* **Channel** belongs to the transaction, not to the node. Each line proposes one — a channel named in the payload
  (`<Channel>`, `"channel"`, `Channel: …`, normalised to `[A-Z0-9_]`), else the node's configured channel — and
  `TransactionCorrelationService` then gives every entry of the transaction the channel of its earliest hop, the
  same value `transaction_traces.channel` holds. A line with no transaction reference stores no channel. When a hop
  that arrives later turns out to be the earliest, the rows already stored for that transaction are re-stamped
  (`LogEntryRepository.applyChannelToTransaction`, served by `idx_log_tx_id`).
* `PayloadFieldExtractor` (all formats): transaction reference (T24 FT reference preferred — `nibTransactionNumber`, `OrgnlTxId`, `EndToEndId`, `requestId` — then explicit ids, then `TX-…`), IPS message ID, ISO 20022 status and reject reason (`StsRsnInf/Rsn` + `AddtlInf`), response codes (`ResponseCode`, `resultCode`, `resultcode = …`), amounts (sign and separators kept), currency, accounts, phone, names, banks, remittance text.
* Time stamps: `yyyy-MM-dd[ T]HH:mm:ss[.,]fraction` with optional `Z`/offset; zone-less values are read in the node's time zone. An entry without a readable time stamp is skipped (`UNPARSEABLE_TIMESTAMP`), never stamped "now".

### 4.2 Pipeline (`LogIngestionService`, `service/ingestion`)

1. `ByteLineReader` reads bytes from the resume offset (exact offsets; LF/CRLF/CR; BOM; invalid UTF-8 counted; 1 MiB line cap).
2. `EntryStream`: entries → `SecretRedactor` → node parser → `InfrastructureNoiseFilter` → entries to store; every entry is counted once as stored, filtered or skipped (with a reason). Preflight rejects a file not in the node's format before anything is committed.
3. Every 500 kept entries (`nib.ingestion.chunk-size`), `IngestionChunkWriter.write` runs **one transaction** that:
   - inserts the log rows (Hibernate JDBC batching, `rewriteBatchedStatements`, pooled keys → multi-row INSERTs);
   - correlates every transaction reference of the chunk (one look-up query);
   - raises de-duplicated alerts for live failures and counts back-filled ones on the job;
   - increments node counters atomically and degrades an ONLINE node on a live CRITICAL entry;
   - records the job's resume point (`lines_read`, `processed_bytes` = end of the last complete entry) and counters.
4. Transient errors retry the chunk up to three times; a chunk that still fails is written entry by entry; a rejected entry is skipped and counted.
5. Between chunks the worker checks for interruption (shutdown): the job is re-queued at start-up and resumes after its last committed entry.

### 4.3 Jobs (`service/ingestion`, `service/watcher`)

* **Upload:** the multipart stream is copied to `NIB_INGESTION_SPOOL_DIR/upload-<uuid>.part` (POSIX mode 600), fingerprinted (content SHA-256 and prefix digests), registered under the node's row lock (`IngestionJobRegistry`: duplicate → `409`; queue full → `503`; continues a failed or shorter earlier delivery when the content matches) and queued. The spool file is deleted when the job ends.
* **Watcher** (`ScheduledLogWatcher`): lists the watch folders without following links, waits until files are stable, routes them (`NodeRouter`), inspects them (`FileInspector`), and registers them the same way; the file is moved atomically into `processing/<node>/<job>_<name>` and the job queued. A file below `<node>/history/` is claimed with `is_online = false`, so every entry of it is stored as history whatever its time stamps say. See [docs/OPERATIONS.md](docs/OPERATIONS.md).
* **Dispatcher** (`IngestionDispatcher`): QUEUED and due RETRYING jobs run on `nib.ingestion.workers` threads (default 3), at most one per node; RUNNING jobs not running on this instance are re-queued (all at start-up).
* **Runner** (`IngestionJobRunner`): COMPLETED / REJECTED / RETRYING (back-off 30 s doubling to 30 min) / FAILED after 8 attempts; archives watcher files to `processed|failed|rejected/<node>/`; alerts on watcher failures and rejections; one back-fill summary alert per job.
* **Retry** (`IngestionRetryService`): failed or fixable rejected folder deliveries only, from their own archive, as a new job (`retry_of_job_id`) that continues where the old one stopped.

### 4.4 Correlation and latency

For each entry with a transaction reference: find or create the trace (case-insensitive), enrich empty trace fields, keep the decisive response code and the first reject reason, add or extend the hop for (node, service) — a hop spans from its earliest to its latest entry. After the chunk: rank hops by their first entry (pipeline order breaks ties), recompute timings, derive hop and trace status with `TraceStatusEvaluator` (failure code → FAILED; success code → SUCCESS; ERROR hop → FAILED; final hop → SUCCESS; else IN_PROGRESS) and set `updated_at`. `TraceTimeoutService` (every 60 s) marks IN_PROGRESS traces without new evidence for the configured transaction time-out (Settings → Transactions & nodes) as TIMED_OUT.

```
hops ordered by request_timestamp (first line)
hop[0].latency  = hop[0].last_line  - hop[0].first_line
hop[i].latency  = hop[i].first_line - hop[i-1].first_line     (i > 0)
trace.total     = max(last line of any hop) - hop[0].first_line
```

No default values or minimum floors are applied.

---

## 5. Search, paging and statistics

### 5.1 Log search (`persistence/LogSearch`)

| `searchIn` | Predicate | Index |
| :--- | :--- | :--- |
| `TEXT` | Words of ≥ 3 characters → `MATCH(message, service_name) AGAINST('+w1* +w2*' IN BOOLEAN MODE)` (max 8 words). No such word → escaped `LIKE '%term%'` on message and service. | FULLTEXT |
| `TRANSACTION` | `transaction_id LIKE 'term%'` (escaped) | `idx_log_tx_id` |
| `CUSTOMER` | `account_number IN (…) OR phone_number IN (…)`; phone variants `09…`, `+2519…`, `2519…` | `idx_log_account`, `idx_log_phone` |
| `AUTO` (default) | One token containing a digit → transaction prefix OR exact customer value; otherwise `TEXT` | |

Boolean-mode operators in user input are stripped. Look-ups that compare customer identifiers write `PII_LOOKUP` to the security audit log. On H2 the FULLTEXT predicate is emulated by the `FTS_MATCH` alias (tests only).

### 5.2 Capped totals
`GET /api/logs` returns an exact `totalItems` up to the configured count cap (Settings → Logs & export, 10,000). Beyond it the count stops, `totalItems` = 10,000 and `totalCapped: true` (UI shows "10,000+").

### 5.3 Statistics
* `/api/logs/stats`: one `GROUP BY log_level, is_online` query; `/api/transactions/stats`: one `GROUP BY status` query plus average latency (24 h) and hop count.
* Both statistics and both trend series are cached for `nib.cache.stats-ttl` (5 s), so the database computes each aggregate at most once per TTL however many consoles are open.
* `/api/servers` reads the stored per-node counters (no per-node COUNT). `ServerStatsReconciler` re-bases them on the stored rows every 10 minutes.

---

## 6. REST API

All endpoints are under `/api` and require `Authorization: Bearer <JWT>` except `POST /api/auth/login`. List endpoints accept `page` (≥ 0) and `size` (1–100). Errors share one body:

```json
{ "timestamp": "...", "status": 409, "code": "DUPLICATE_FILE", "error": "Conflict", "message": "...", "path": "/api/logs/upload" }
```

### 6.1 Authentication — `/api/auth`
| Method | Path | Access | Purpose |
| :--- | :--- | :--- | :--- |
| POST | `/login` | public | `{username, password}` → `{token, tokenType, username, fullName, email, roles, permissions, passwordChangeRequired, features}`. 401 on bad credentials, 429 when locked out. |
| GET | `/me` | authenticated | Current profile (re-read from the database) |
| PUT | `/password` | authenticated | `{currentPassword, newPassword}`; revokes earlier tokens and returns a new one |
| POST | `/logout` | authenticated | Revokes all tokens of the account |

While `passwordChangeRequired` is true every other endpoint returns `403 PASSWORD_CHANGE_REQUIRED`.

### 6.2 Logs and ingestion
| Method | Path | Permission | Notes |
| :--- | :--- | :--- | :--- |
| GET | `/api/logs/channels` | LOGS_VIEW | Channel codes for the filter: those configured on nodes plus those read from stored entries, sorted |
| GET | `/api/logs` | LOGS_VIEW | Filters `serverName`, `logLevel`, `isOnline`, `businessOnly`, `channel` (code, case-insensitive), `from` / `to` (date range, both ends inclusive — a plain date `2026-09-25` covers that whole day, a date and time `2026-09-25T09:30` is taken as written; 400 on an unreadable value or a range that ends before it starts), `search` (≤ 200 chars), `searchIn`; `sortBy` ∈ timestamp, logLevel, serverName, serviceName, transactionId, id; `direction`. Returns `{logs, currentPage, totalItems, totalPages, totalCapped}` |
| GET | `/api/logs/{id}` | LOGS_VIEW | Masked entry |
| POST | `/api/logs/{id}/unmask` | PII_DECRYPT | `{justification}` 10–500 chars → clear values; audited |
| GET | `/api/logs/export` | LOGS_EXPORT | Same filters; CSV attachment, headers `X-Export-Rows`, `X-Export-Truncated` |
| GET | `/api/logs/stats` | LOGS_VIEW | Counters by level and mode, active alerts |
| GET | `/api/logs/stats/timeseries?range=24h\|7d\|30d` | LOGS_VIEW | Zero-filled buckets per level |
| POST | `/api/logs/upload` | SERVERS_MANAGE | multipart `file` and **required** `serverName` (a registered node) → `202 {jobId, status, serverName, fileName, message, job}`; 400 (no / unknown node, type, empty) / 409 `DUPLICATE_FILE` / 503 `INGESTION_QUEUE_FULL`; a file in another format ends REJECTED `FORMAT_MISMATCH` |
| POST | `/api/logs/simulate` | SERVERS_MANAGE | 404 unless simulation is enabled |
| GET | `/api/ingestion/jobs` | SERVERS_MANAGE | Filters `status` (comma list), `source`, `serverName` (`_unrouted` = no node), `from`/`to` (ISO date or date-time), `q` (file name, literal); newest first `{jobs, currentPage, totalItems, totalPages}` |
| GET | `/api/ingestion/jobs/{id}` | SERVERS_MANAGE | Job with `progressPercent`, counters (stored, filtered, skipped, redacted, future-dated, back-filled errors), `reasonCode`, `attempts`, `nextRetryAt`, related jobs, `sourcePath` (relative), `retryable`, `nodeChoiceRequired`, `durationMs`; server paths are never returned |
| POST | `/api/ingestion/jobs/{id}/retry?serverName=` | SERVERS_MANAGE | `202` new job; `serverName` only for unattributed files; 409 `JOB_NOT_RETRYABLE` / `JOB_SUPERSEDED` / `RE_UPLOAD_REQUIRED` / `FILE_GONE`; audited `INGESTION_RETRY` |
| GET | `/api/ingestion/status` | SERVERS_MANAGE | Watcher (last scan, problem, unstable / stuck files), disks (free bytes, low), workers, per node (waiting files, in progress, 24 h outcomes, last delivery, expected interval, silent), unattributed files |

### 6.3 Transactions — `/api/transactions` (LOGS_VIEW)
| Method | Path | Notes |
| :--- | :--- | :--- |
| GET | `/` | `status` (SUCCESS, FAILED, IN_PROGRESS, TIMED_OUT), `search` (reference prefix, IPS message ID, bank code, or exact account / phone — audited), sort → `{transactions, currentPage, totalItems, totalPages}` |
| GET | `/{txId}` | Trace with hops (masked), `responseCode`, `rejectReason`, hop `responseCode` |
| GET | `/{txId}/logs` | Correlated log lines (masked) |
| GET | `/stats`, `/stats/timeseries?range=` | Outcome counters (incl. `timedOutCount`; `averageLatencyMs` null when nothing was measured in 24 h) and trend |

### 6.4 Servers — `/api/servers`
| Method | Path | Permission |
| :--- | :--- | :--- |
| GET | `/`, `/{name}`, `/{name}/stats` | LOGS_VIEW |
| POST | `/{name}/status` `{status: ONLINE\|DEGRADED\|OFFLINE}` | SERVERS_MANAGE |
| PUT | `/{name}/metrics` `{cpuPercent, memoryPercent, diskPercent}` (0–100) | SERVERS_MANAGE |
| POST | `/` `{name, displayName, ipAddress, environment, serverType, logFormat, description, pipelineOrder?, terminalHop?, channel?, fileNamePatterns?, timeZone?, minLevel?, expectedIntervalMinutes?}` — creates the node's drop folder | ADMIN |
| PUT | `/{name}` (same fields except name; the profile is replaced as sent) | ADMIN |
| DELETE | `/{name}` — 409 while logs reference the node | ADMIN |

Node names match `^[a-z0-9][a-z0-9-]{2,63}$` and cannot be renamed.

### 6.5 Alerts and incidents (ALERTS_MANAGE)
| Method | Path | Notes |
| :--- | :--- | :--- |
| GET | `/api/alerts` | `severity`, `acknowledged`, `search` → `{alerts, …, unacknowledgedCount}` |
| GET | `/api/alerts/active` | Unacknowledged alerts |
| POST | `/api/alerts/{id}/acknowledge` | |
| POST | `/api/alerts/{id}/dispatch-email` | `{dispatched, message}`; false when disabled or failed |
| GET | `/api/incidents` | `status`, `severity`, `server`, `search` |
| GET | `/api/incidents/summary` | `{open, investigating, resolved, closed, critical, high}` |
| GET | `/api/incidents/assignees` | Enabled users with ALERTS_MANAGE |
| GET | `/api/incidents/{id}` | `{incident, relatedAlert, relatedTransaction, relatedLogs}` |
| POST | `/api/incidents` | `{title?, serverName, serviceName?, severity?, summary, alertId?, transactionId?, assignedTo?, investigationNotes?}` → 201; 409 if the alert is already escalated |
| PUT | `/api/incidents/{id}/status` | `{status}`; CLOSED is terminal (409) |
| PUT | `/api/incidents/{id}/assign` | `{assignedTo: username \| null}` |
| POST | `/api/incidents/{id}/notes` | `{note}` 1–2000 chars |

### 6.6 Administration
| Method | Path | Permission | Notes |
| :--- | :--- | :--- | :--- |
| GET/POST | `/api/users` | ADMIN | Create: `{username, password, fullName, email, department, roles}`; password policy enforced; account must change password at first login |
| GET/PUT/DELETE | `/api/users/{id}` | ADMIN | Edit profile; delete = soft delete (self and last admin protected) |
| PUT | `/api/users/{id}/status`, `/{id}/roles`, `/{id}/password` | ADMIN | Enable/disable, roles, reset password (revokes tokens, forces change) |
| POST | `/api/users/{id}/unlock` | ADMIN | Clears one account's sign-in lockout; the password is unchanged. Audited as `USER_UNLOCKED` |
| POST | `/api/users/lockouts/clear` | ADMIN | Clears every lockout, accounts **and** client addresses; answers `{cleared}`. The only way to release a throttled address. Audited as `LOGIN_LOCKOUTS_CLEARED` |
| GET/POST | `/api/roles`, GET `/api/roles/permissions` | ADMIN | Role names `ROLE_[A-Z0-9_]{2,45}` |
| PUT/DELETE | `/api/roles/{id}` | ADMIN | Built-in roles cannot be deleted; ROLE_ADMIN permissions are fixed; 409 while assigned |
| GET | `/api/audit/pii` | PII_DECRYPT | `operator`, `recordId`, `from`, `to` (ISO dates) |
| GET | `/api/admin/retention` | ADMIN | Policy and last run |
| POST | `/api/admin/retention/run` | ADMIN | 409 when retention is disabled or already running |
| GET | `/api/admin/settings` | ADMIN | `{total, groups: [{id, label, description, settings: [{key, label, description, type, value, defaultValue, min, max, unit, updatedAt, updatedBy}]}], context: {diskFreeBytes}}`; `type` is `BOOLEAN`, `INTEGER`, `LONG`, `TEXT`, `EMAIL`, `EMAIL_LIST` or `CRON`. `context.diskFreeBytes` is the smallest free space the monitor can see, so the page can warn before a low-disk floor is set above it |
| PUT | `/api/admin/settings` | ADMIN | `{values: {key: value}}` — validated as one change (400 names the offending setting and stores nothing); the answer adds `changed: [keys]`. Applies without a restart; written to the security audit log as `SETTING_CHANGED` |
| POST | `/api/admin/settings/reset` | ADMIN | Restores every shipped default |

### 6.7 Assistant — `/api/chat` (CHAT_ACCESS)
`POST {query}` (≤ 500 chars) → `{type, reply, data}`. Types: `GREETING`, `TRANSACTION_TRACE`, `TRACE_NOT_FOUND`, `SERVERS_STATUS`, `ERROR_LOGS`, `NO_ERRORS`, `ALERTS`, `NO_ALERTS`, `INCIDENTS`, `STATS_SUMMARY`, `CODE_EXPLANATION` (ISO 8583 response codes, ISO 20022 status and reason codes), `HELP`, `GENERIC_SEARCH`. Replies are PII-masked.

### 6.8 Operational endpoints (no `/api` prefix)
| Path | Access | Content |
| :--- | :--- | :--- |
| `/actuator/health` | public (status only); component details for administrators | db, diskSpace, logWatcher, ingestion |
| `/actuator/health/liveness`, `/actuator/health/readiness` | public | Probes |
| `/actuator/info` | public | Name, version |
| `/docs` (Swagger UI), `/v3/api-docs` (OpenAPI JSON) | `dev` and `uat` profiles only (`SPRING_PROFILES_ACTIVE=prod,uat` for UAT); refused in production by `ProductionSafetyValidator` | OpenAPI |

---

## 7. Configuration

Configuration comes from two places.

**`application.yml`** holds what belongs to the host and its secrets — values that cannot change while the process runs. Secrets and site values come from environment variables (full list in [docs/GO_LIVE_RUNBOOK.md](docs/GO_LIVE_RUNBOOK.md) and `deploy/systemd/nib-monitor.env.example`).

| Key | Default | Purpose |
| :--- | :--- | :--- |
| `spring.flyway.locations` | `classpath:db/migration/{vendor}` | Migrations |
| `spring.jpa.hibernate.ddl-auto` | `validate` | Refused at start-up if set to anything else outside dev/test |
| `spring.jpa.properties.hibernate.jdbc.batch_size` | 500 | Insert batching |
| `spring.datasource.hikari.maximum-pool-size` / `minimum-idle` | 15 / 3 | |
| `spring.servlet.multipart.max-file-size` | 50MB | |
| `nib.security.jwt.secret` / `nib.security.aes.master-key` | — | `NIB_JWT_SECRET`, `NIB_AES_MASTER_KEY`; the application refuses to start without them |
| `nib.security.cors.allowed-origins` | empty (same origin) | `NIB_CORS_ALLOWED_ORIGINS` |
| `nib.log.watcher.directories` | `./data/logs/watch/incoming` | `NIB_LOG_WATCHER_DIRS`; the folder layout is created on these at start-up |
| `nib.log.watcher.interval-ms` / `node-folder-permissions` | 3000 / `rwxrwx---` | Scan cadence (`@Scheduled`) and permissions of new node folders |
| `nib.ingestion.workers` / `dispatch-interval-ms` / `spool-dir` | 3 / 2000 / `./data/spool` | Fixed thread pool and its tick; private spool for uploads |
| `nib.time.zone` | server zone | `NIB_TIME_ZONE`: zone of stored timestamps |
| `spring.task.scheduling.pool.size` | 4 | Rules, time-outs, retention and the watcher run independently |
| `nib.alerts.rules.interval-ms` / `initial-delay-ms` | 60000 / 30000 | How often the rules are evaluated (the thresholds are settings) |
| `nib.transactions.timeout-check-ms` | 60000 | How often stalled transactions are looked for (the time-out is a setting) |
| `nib.cache.stats-ttl` | 5s | Dashboard aggregates; the cache is built at start-up |
| `nib.stats.reconcile-interval-ms` | 600000 | Node counter reconciliation |
| `nib.alerts.email.smtp-password` | — | `NIB_SMTP_PASSWORD`; encrypted into `system_configs` on the first start |
| `nib.features.simulation-enabled` | false | |

**`app_settings` (the Settings page)** holds every operational parameter. `SettingsService` reads them when they are used, so a change applies to the next rule evaluation, request or ingestion chunk — no restart — and `SETTING_CHANGED` goes to the security audit log. Each key is the property it replaced without the `nib.` prefix; on the first start after the upgrade it is seeded once from that property (or the environment variable an earlier release used) and the database owns it from then on.

| Group | Settings (default) |
| :--- | :--- |
| Alert rules | `alerts.rules.enabled` (true), `alerts.live-window-minutes` (15; plus the node's delivery interval, 0 = every entry is live), `burst-threshold` (5) / `window-seconds` (60), `latency-threshold-ms` (3500), `cooldown-minutes` (15), `silence-minutes` (0 = off), `stuck-file-minutes` (30) |
| Alert e-mail | `alerts.email.enabled` (false), `auto-dispatch-critical` (false), `from` (`alerts@nibbank.et`), `to` (`operations@nibbank.et`, comma-separated) |
| Transactions & nodes | `transactions.timeout-minutes` (15; 0 = never TIMED_OUT), `nodes.recovery-quiet-minutes` (30; 0 = no automatic recovery) |
| Ingestion | `ingestion.chunk-size` (500), `max-queued-uploads` (20), `min-free-bytes` (2 GiB), `max-line-bytes` (1 MiB), `max-entry-lines` (1000), `max-entry-chars` (262144), `stale-running-minutes` (10) |
| Folder watcher | `log.watcher.stable-scans` (2), `min-stable-ms` (5000), `max-depth` (4), `max-file-bytes` (5 GiB), `gzip-max-ratio` (200) |
| Logs & export | `logs.count-cap` (10000), `logs.query-timeout-ms` (10000), `export.max-rows` (10000) |
| Sign-in & sessions | `security.login.max-attempts-per-user` (5) / `per-ip` (50), `window-minutes` (15), `lock-minutes` (15), `security.jwt.expiration-ms` (86400000 = 24 h) |
| Data retention | `retention.enabled` (false), `logs-days` (180), `traces-days` (180), `alerts-days` (365), `archive-days` (30; never `failed/`), `batch-size` (5000), `cron` (`0 30 2 * * *`) |

**What the page shows.** Thirty-eight parameters is a long page, and most of them are commissioning values. Two things narrow it, and neither changes a value or any behaviour:

- **Common** — the view the page opens on: the seventeen parameters operations comes back to (alert thresholds and recipients, the transaction time-out and node recovery, the low-disk floor, the export limit, the sign-in lockout and session length, whether data is deleted and how long log entries are kept). It is a property of the parameter, marked in `settings/SettingsCatalog` (`COMMON`) and carried on each `SettingDTO` as `common`, so it is the same for everyone. **All** has every parameter, one click away — never behind a search.
- **Hidden** — per administrator, stored in `app_settings_hidden` and carried as `hidden` on each `SettingDTO`. `PUT /api/admin/settings/hidden` takes `{"keys": [...]}`, the *complete* set rather than a delta, so the call is idempotent; an empty list shows everything again, and a key outside the catalogue is refused with 400 without storing anything. A hidden parameter is still listed by `GET /api/admin/settings` (the Hidden view has to be able to offer it back) but the page will not edit it until it is shown again, and hiding one puts any unsaved edit of it back to the stored value.

Hiding is not `SETTING_CHANGED`: nothing about the running system changed, so it is an ordinary application log line, not a security-audit entry.

Every value is validated against the catalogue (type and range) before it is stored, in the API and again in the page, so an unusable combination cannot be saved.

Profiles: `dev` (local MySQL, demo personas, development secrets, simulation on), `test` (H2, Flyway H2 mirror), `prod` (secrets from environment, no demo data). `ProductionSafetyValidator` refuses to start a non-dev/test profile with development secrets, demo seeding, a schema-mutating `ddl-auto`, or `flyway.clean` enabled.

---

## 8. Build, test and package

| Command | Result |
| :--- | :--- |
| `cd backend && mvn test` | Backend tests on H2 (built by the Flyway H2 mirror) |
| `cd backend && mvn verify` | Tests plus the JaCoCo gate (≥ 70 % line coverage on the service layer); report `backend/target/site/jacoco/index.html` |
| `cd backend && mvn clean package` | Builds the React UI (frontend-maven-plugin, Node downloaded into `backend/target/node`) and produces `backend/target/nib-monitor-1.0.0.jar` with the UI embedded |
| `mvn clean package -Dfrontend.skip=true` | Backend only |
| `mvn clean package -Dfrontend.nodeDownloadRoot=<mirror>` | Offline build servers with an internal Node mirror |
| `cd frontend && npm test && npm run lint` | Frontend tests and lint |
| `cd frontend && npm run dev` | Vite dev server (proxies `/api` to `:8080`) |

MySQL-only test suites (opt-in, scratch schema only):

```bash
NIB_IT_MYSQL_URL='jdbc:mysql://localhost:3306/nib_it?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC' \
  mvn test -Dtest=MySqlCompatibilityTest
NIB_LOADTEST_MYSQL_URL='jdbc:mysql://localhost:3306/nib_load?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC' \
  NIB_LOADTEST_LINES=1000000 mvn test -Dtest=IngestionLoadTest     # report: backend/target/load-test-report.md
```
