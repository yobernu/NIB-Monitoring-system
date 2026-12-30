# Architecture
## NiB Monitor — Log Monitoring & Transaction Correlation System

| Property | Value |
| :--- | :--- |
| System version | 1.0.0 |
| Status | Pre-production — pending UAT sign-off |
| Audience | Solution architects, security architects, technical reviewers |

This document explains how the system is structured and why. Requirements are in [RAD.md](RAD.md), component design in [SDD.md](SDD.md), schemas and APIs in [TECHNICAL.md](TECHNICAL.md).

---

## 1. Overview

NiB Monitor is a single Spring Boot application (modular monolith) that serves a React single-page application and a REST API, backed by one MySQL 8 schema. It runs on one on-prem Linux server behind the bank's TLS reverse proxy.

```mermaid
graph LR
    subgraph Nodes["Monitored nodes"]
        N1[nib-superapp-srv01]
        N2[nib-wso2-esb01]
        N3[nib-ethswitch-gw01]
        N4[nib-t24-core01]
    end
    N1 & N2 & N3 & N4 -- "log files (folder drop)" --> W[Watched folders]
    N1 & N2 & N3 & N4 -- "metrics agent (HTTPS)" --> P
    Ops[Operators' browsers] -- HTTPS --> P[nginx TLS proxy]
    P -- "HTTP 127.0.0.1:8080" --> App
    subgraph App["NiB Monitor (Spring Boot JAR)"]
        UI[React SPA (static)]
        API[REST API + Spring Security]
        ING[Ingestion jobs + watcher]
        COR[Correlation]
        ALR[Alert rules, e-mail]
        RET[Retention]
    end
    W --> ING
    App -- JDBC --> DB[(MySQL 8: niB_mOnitor)]
    ALR -- SMTP/STARTTLS --> Mail[Bank SMTP relay]
```

### 1.1 Tenets
1. **Secure by default.** Every API call is authenticated and authorised per permission; customer PII is masked on the way out; production refuses to start with unsafe configuration.
2. **Evidence over claims.** Latencies come from log timestamps; e-mail results are reported as they happened; unknown codes are not explained.
3. **Exactly-once ingestion.** Data and progress commit together; files are claimed atomically; duplicates are refused.
4. **The database owns integrity.** Versioned migrations, unique keys, append-only triggers; the application validates the schema but never alters it at runtime.
5. **Bounded work per request.** Indexed queries, capped counts, cached aggregates, background ingestion.

---

## 2. Subsystems

### 2.1 Ingestion
Two entry points share one job queue and pipeline (`IngestionJobRegistry` → `IngestionDispatcher` → `IngestionJobRunner` → `LogIngestionService` / `EntryStream` → `IngestionChunkWriter`):
* **Folder deliveries** (`service/watcher/ScheduledLogWatcher`, every 3 s) — the production data source: stable files are routed to their node (sub-folder or file-name patterns, never a default), inspected (links, size, binary, gzip limits), fingerprinted and registered under the node's lock (new / duplicate / continues an earlier delivery), claimed by an atomic move into `processing/<node>/` and queued; outcomes are archived per node (`processed`, `failed`, `rejected`, `duplicates`). Every delivered file gets a job.
* **Upload** (`POST /api/logs/upload`, for a named node): the file is spooled privately, fingerprinted and queued. The request returns `202` immediately.
* **Dispatcher**: the database is the queue; a worker pool runs at most one job per node; transient database errors are retried with back-off; crashed jobs are re-queued and resume at the exact byte offset after their last committed entry.
* **Entries**: bytes → lines → multi-line entries → secret redaction → the node's own parser (no cross-format fallback) → noise filter → chunks.

Lines are sanitised, noise-filtered and parsed outside transactions, then written 500 per transaction together with correlation, alerts, node counters and the job's resume point.

### 2.2 Correlation
Per chunk, all affected traces are loaded with their hops in one query; lines are applied in file order; timings are recomputed from timestamps. Concurrency is handled by the database: the unique `transaction_id` index makes a second creator fail, its chunk rolls back and retries, and the retry finds the trace. There is no JVM-wide lock.

### 2.3 Privacy and audit
`PiiMasker` masks account and phone numbers in structured fields and free text for every response, export, alert, incident, e-mail and assistant reply. Unmasking requires `PII_DECRYPT` and a justification and writes to `pii_audit_logs`, which the application only inserts into and MySQL triggers protect from `UPDATE` and `DELETE`. Look-ups by customer identifier are written to the security audit log.

### 2.4 Alerting and incidents
Alerts for *live* ERROR and CRITICAL entries (one per node, service and level while open) and one summary per back-filled file; scheduled rules for bursts, slow and timed-out transactions, node status, silent nodes, failed / rejected / stuck deliveries and low disk — all de-duplicated by rule key with a cooldown. A live CRITICAL degrades a node automatically; it recovers by itself, and an operator's status is never overridden. Incidents carry the workflow (status, owner, notes) and link back to their alert.

### 2.4a Run-time configuration
Operational parameters — alert thresholds, ingestion and watcher limits, log query bounds, the sign-in lockout, the session length and the retention policy — live in `app_settings` and are edited by administrators on the Settings page. `SettingsService` caches them and the services read them at the moment they are used, so a change applies to the next evaluation, request or ingestion chunk without a restart; every change is audited. The deployment configuration keeps only what belongs to the host: secrets, directories, ports, thread-pool sizes and scheduler cadences. See ADR-12.

What the page *shows* is separate from what it configures, and neither narrowing changes a value or any behaviour: the catalogue marks the parameters operations revisits so the page can open on them (**Common**, the same for everyone, with **All** one click away), and `app_settings_hidden` records what each administrator has taken off their own page (**Hidden**), per administrator so that one person tidying up can never remove a control from a colleague.

### 2.5 Access control
Stateless JWT (HS384) carries identity only. On every request the filter reloads the account, its roles and permissions and checks the token against the account's credential stamp, so disabling an account, changing roles or a password takes effect immediately and revokes old tokens.

### 2.6 Presentation
React SPA with URL routing, permission-filtered navigation, lazy-loaded pages and a shared telemetry provider that polls only while the tab is visible. The UI never decides access on its own; it hides what the API would refuse.

---

## 3. Logical components

| Layer | Components |
| :--- | :--- |
| Web | `*Controller`, `SpaForwardController`, `ApiExceptionHandler` (uniform errors) |
| Security | `SecurityConfig`, `JwtAuthenticationFilter`, `JwtTokenProvider`, `LoginAttemptService`, `PasswordPolicy`, `ProductionSafetyValidator` |
| Domain services | `LogIngestionService`, `service/ingestion` (`EntryStream`, `IngestionChunkWriter`, `IngestionJobService`, `IngestionJobRegistry`, `IngestionDispatcher`, `IngestionJobRunner`, `IngestionRetryService`, `IngestionStatusService`), `service/watcher` (`ScheduledLogWatcher`, `NodeRouter`, `FileInspector`), `TransactionCorrelationService`, `TraceStatusEvaluator`, `TraceTimeoutService`, `NodeStatusService`, `IngestionRuleService`, `RuleAlertPublisher`, `AlertingService`, `AlertRuleService`, `PiiAuditService`, `TelemetryStatsService`, `TelemetryTrendService`, `ServerStatsReconciler`, `RetentionService`, `ChatbotService`, `ResponseCodeDictionary`, `EncryptionService`, `SettingsService` (+ `settings/SettingsCatalog`) |
| Persistence | Spring Data repositories, `LogEntryRepositoryImpl` (capped paging), `LogSearch`, `FullTextFunctionContributor`, Flyway migrations |
| Frontend | `api/client`, `auth/*`, `layout/*`, `state/*` (session, telemetry), `pages/*`, `components/*` |

---

## 4. Architectural decision records

### ADR-01 Strategy pattern for log parsing
Each format has its own parser behind `LogParser` (`parse(LogRecord, NodeContext)` → parsed or skipped with a reason); the registry selects strictly by the node's configured format, and the node — not the line — decides attribution. New formats are added without touching the pipeline. *Rejected:* trying every parser on every line (a line in the wrong format was silently mis-read or stored with invented values).

### ADR-02 Folder watching with atomic claim and checksums
Polling (3 s) instead of OS file events, for portability across Linux and Windows file shares. Files are only taken when size and modification time are unchanged over two scans, registered in the database before an atomic move, and de-duplicated by the SHA-256 of their content per node; prefix fingerprints let a grown copy continue after the content already stored. *Rejected:* reading files in place (a crash would re-ingest from the start) and file-age-only stability (copies that keep the source's modification time were taken half-written).

### ADR-03 Chunked transactions with the resume point inside the transaction
Writing 500 entries, their correlation and the job's resume point (the exact byte offset after the last complete entry) in one transaction gives exactly-once ingestion after crashes. *Rejected:* per-line transactions (too slow: the first release committed several times per line) and one transaction per file (huge rollbacks, long locks).

### ADR-04 Business vs infrastructure separation at query time
Noise is dropped at ingestion; the "business transactions only" view is a query filter on the transaction ID so nothing is lost if the definition changes.

### ADR-05 MySQL with Flyway and pooled keys
Flyway owns the schema (`ddl-auto: validate`); pre-Flyway databases are baselined and upgraded by idempotent migrations. High-volume tables take keys from pooled blocks (`id_generators`, 500 per block) because IDENTITY keys prevent Hibernate from batching INSERTs. *Rejected:* `ddl-auto: update` (uncontrolled schema changes in production), start-up auto-increment "resynchronisation" (runtime DDL).

### ADR-06 Single deployable JAR
`mvn package` builds the React app and embeds it; one artifact, one port, same-origin API (no CORS in production). Built assets are not committed.

### ADR-07 Asynchronous uploads
Large uploads are spooled and queued (bounded queue, `503` when full) so request threads are never tied up for minutes; progress is exposed through ingestion jobs.

### ADR-08 Index-aware search planner
`LogSearch` maps the search box to FULLTEXT word-prefix search, transaction-ID prefix or exact customer look-ups, each served by an index. *Rejected:* `LIKE '%x%'` across five columns (full scans at scale). Known limitation: a word present in a large share of all lines still requires sorting many matches.

### ADR-09 Capped counts and short-TTL caches
Exact totals are computed only up to 10,000 rows; dashboard aggregates are cached for 5 s and shared by all viewers. Polling consoles therefore cost the database a bounded amount.

### ADR-10 Rule-based assistant
Keyword intents over live data and a static ISO 8583 / ISO 20022 dictionary. Deterministic, auditable, no data leaves the bank. *Rejected:* external LLM services (data residency and confidentiality).

### ADR-11 Retention by batched deletes, opt-in
Small transactions (5,000 rows) so ingestion is not blocked; audit, incidents and accounts are never purged; disabled until an administrator sets the bank's retention periods on the Settings page.

### ADR-12 Operational parameters in the database, not the environment file
Thresholds and limits are read through `SettingsService` when they are used, from a catalogue (`settings/SettingsCatalog`) that also defines each parameter's type, range and default; the API, the page and the seeding all validate against it. Administrators tune the system without a root shell or a restart, and every change is attributable. Secrets and anything fixed at start-up (thread pools, scheduler cadences, directories, the cache TTL) deliberately stay in `application.yml`. The retention purge, whose cron expression is itself a setting, is registered as a `Trigger` instead of `@Scheduled` so a new schedule takes effect immediately. *Rejected:* a restart-only environment file (operations could not tune alert noise without a change request) and a free-form key/value table (nothing to validate against, and no way to render a page from it).

---

## 5. Security architecture

| Threat | Control |
| :--- | :--- |
| Unauthenticated access | `/api/**` authenticated; only `POST /api/auth/login` public; health/info expose status only |
| Privilege escalation | Permission checks on every endpoint; authorities reloaded per request; last-admin and self-delete protection |
| Credential attacks | BCrypt(12), password policy, per-account and per-IP lockout, forced change of bootstrap passwords |
| Token theft / replay | 24 h expiry, revocation on logout / password change / disable, strict token format |
| PII exposure | Masking on output, justified and audited unmasking, append-only audit enforced by triggers, PII-masking log converter (phones and account numbers) |
| Injection | JPA criteria with bound parameters, LIKE escaping, boolean-mode operators stripped, CSV formula neutralisation, log-forging sanitisation |
| Malicious files | Type and size checks, server-chosen spool names, control characters stripped, fields clipped |
| Browser attacks | CSP `default-src 'self'`, frame-deny, no-referrer, HSTS, Permissions-Policy, same-origin API |
| Misconfiguration | `ProductionSafetyValidator`: missing/weak/public secrets, demo seeding, schema-mutating `ddl-auto`, Flyway clean |
| Data loss | Nightly encrypted `mysqldump`, exactly-once ingestion, retention opt-in |

Full checklist with test references: [docs/SECURITY_REVIEW.md](docs/SECURITY_REVIEW.md).

---

## 6. Deployment view

| Element | Choice |
| :--- | :--- |
| Host | One Linux server (systemd service `nib-monitor`, user `nibmon`), Java 21 |
| Network | Application bound to `127.0.0.1:8080`; nginx terminates TLS 1.2+ and forwards `X-Forwarded-*` |
| Database | MySQL 8, schema `niB_mOnitor`, accounts `nib_migrator` (DDL), `nib_app` (DML), `nib_backup` (read for dumps) |
| Files | `/opt/nib-monitor` (JAR), `/var/lib/nib-monitor` (spool, watch folders), `/var/log/nib-monitor` (logs), `/etc/nib-monitor` (env file, backup config) |
| Backups | `nib-monitor-backup.timer` 01:30, encrypted, 14 days |
| Windows alternative | WinSW service wrapper with the same environment variables (no supplied scripts) |

Details: [docs/GO_LIVE_RUNBOOK.md](docs/GO_LIVE_RUNBOOK.md), [docs/OPERATIONS.md](docs/OPERATIONS.md).

---

## 7. Known limitations

| Limitation | Impact | Mitigation |
| :--- | :--- | :--- |
| Single instance | Host failure stops monitoring (no data loss in the source logs) | systemd restart, monitored health endpoint, restore from backup |
| One instance per database | The watcher and the database-backed job queue assume a single application instance (a second one would also run queued jobs) | Run one instance; active/standby DR only |
| Full-text search on very common words | Slower than the 250 ms target at millions of rows | Combine with node/level filters or a more specific term |
| Ingestion throughput depends on MySQL sizing | With a small InnoDB buffer pool, insert speed drops sharply at millions of rows | Size `innodb_buffer_pool_size` as in OPERATIONS.md |
| FR-3.2 (7000-series account check) | Not implemented | Business decision pending |

---

## 8. Review checklist

- [ ] Every new endpoint has a permission check and an RBAC test.
- [ ] New output fields that can hold customer data pass through `PiiMasker`.
- [ ] Schema changes are a new Flyway migration plus its H2 mirror; applied migrations are never edited.
- [ ] Queries on `logs` use an index (check with `EXPLAIN` on MySQL).
- [ ] A new operational parameter is added to `settings/SettingsCatalog` (type, range, default, group) and read through `SettingsService` where it is used — not captured in a constructor. Only host-level or start-up-fixed configuration goes into `application.yml` and the env file example, with a safe production default.
- [ ] No secret, credential or customer data in code, tests, logs or documentation.
