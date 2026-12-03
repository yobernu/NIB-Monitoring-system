# System Design Document (SDD)
## NiB Monitor — Log Monitoring & Transaction Correlation System

| Property | Value |
| :--- | :--- |
| System version | 1.0.0 |
| Status | Pre-production — pending UAT sign-off |
| Audience | Developers, technical leads, reviewers |
| Related | [RAD.md](RAD.md) (requirements), [ARCHITECTURE.md](ARCHITECTURE.md) (structure and decisions), [TECHNICAL.md](TECHNICAL.md) (schema, API, configuration) |

This document describes how each part of the system is designed. To avoid drift, tables of columns, endpoints and settings live only in TECHNICAL.md.

---

## 1. System structure

### 1.1 Tiers

| Tier | Responsibility | Main elements |
| :--- | :--- | :--- |
| Presentation | Operator console | React 18 SPA (Vite build) served by the backend from `/` |
| API | Authentication, authorisation, validation, DTO mapping, PII masking | Spring MVC controllers, Spring Security filter chain, `ApiExceptionHandler` |
| Services | Ingestion, correlation, alerting, incidents, statistics, retention, assistant | `service/*` |
| Persistence | Entities, repositories, search planner, migrations | Hibernate 6.5, Spring Data JPA, Flyway |
| Data | System of record | MySQL 8 (InnoDB, utf8mb4) |

### 1.2 Packaging
One executable JAR (`nib-monitor-1.0.0.jar`) contains the API and the built UI (`static/`). `mvn clean package` runs the frontend build through frontend-maven-plugin; the UI is not committed to the repository. `SpaForwardController` returns `index.html` for client-side routes such as `/logs` or `/incidents`, so deep links and browser refresh work.

### 1.3 Profiles

| Profile | Database | Data | Secrets |
| :--- | :--- | :--- | :--- |
| `dev` | Local MySQL | Demo personas, optional sample logs, simulation on | Public development values (refused in any other profile) |
| `test` | H2 in MySQL mode, schema from the Flyway H2 mirror | Demo personas | Test values |
| `prod` | MySQL from `SPRING_DATASOURCE_URL` | Bootstrap administrator only | Environment only |

---

## 2. Ingestion design

### 2.1 Flow

```mermaid
sequenceDiagram
    participant W as Folder watcher / upload
    participant R as IngestionJobRegistry (node row lock)
    participant D as IngestionDispatcher (DB queue)
    participant J as IngestionJobRunner
    participant S as EntryStream
    participant C as IngestionChunkWriter (1 tx per chunk)
    participant DB as MySQL
    W->>W: stable? route to node, inspect (links, size, binary, gzip), fingerprint
    W->>R: claim (duplicate / continues earlier content / new)
    R->>DB: ingestion_jobs row (CLAIMING → QUEUED after the atomic move)
    D->>DB: QUEUED / due RETRYING → RUNNING (≤ 1 per node)
    D->>J: run(job)
    J->>S: bytes from the resume offset
    loop every 500 kept entries
        S->>S: lines → entries → redact → parse (node format) → noise filter
        S->>C: chunk + entry-boundary position
        C->>DB: INSERT logs / correlate / live alerts / node counters / job progress
    end
    J->>DB: COMPLETED · REJECTED · RETRYING · FAILED
    J->>W: archive file (processed|failed|rejected/<node>/<job>_<name>)
```

### 2.2 Entry handling (`service/ingestion`, `service/parser`)
1. `ByteLineReader`: UTF-8 lines with exact byte offsets (LF, CRLF, CR; BOM skipped; invalid bytes replaced and counted; physical lines capped at 1 MiB).
2. `LogEntryAssembler`: a time-stamp-led line starts an entry; following lines (stack frames, pretty-printed XML / JSON, SQL) belong to it (≤ 1,000 lines / 256 KiB). Lines before the first entry are counted as skipped. Control characters are stripped.
3. `SecretRedactor`: password / PIN / OTP / CVV / token / API-key values and Authorization headers are replaced by `[REDACTED]` before parsing; counted per job.
4. Node parser (`LogParserRegistry.forFormat`, no fallback): the node is authoritative for attribution (a server name in the line is ignored); time stamps are converted from the node's time zone; `PayloadFieldExtractor` reads business fields from the whole entry. An unreadable entry is skipped with a reason (`UNPARSEABLE_TIMESTAMP`, `UNRECOGNISED_FORMAT`).
5. Preflight: no entry start in the first 2,000 lines, or none of the first 200 entries readable → `FormatMismatchException`, job REJECTED, nothing committed.
6. Values are clipped to their column sizes (`PreparedLine`); text fields to 16,000 characters.

### 2.3 Noise filter
`InfrastructureNoiseFilter` decides on level, logger and the first message line: never drops WARN or worse; below WARN drops framework loggers (EF Core, ASP.NET Core, Microsoft.Extensions, System.Net.Http, LinqToDB) and ORM / SQL chatter recognised structurally (`UPDATE <table> SET`, `SELECT <columns> … FROM`, `Executed DbCommand`…). A per-node minimum level (INFO, WARN) drops lower levels. A business message that merely contains "update" or "select" is kept.

### 2.4 Failure handling

| Situation | Behaviour |
| :--- | :--- |
| Lock wait, deadlock, concurrent trace creation | Chunk retried (3 attempts, short back-off) |
| An entry the database rejects | Chunk retried entry by entry; the bad entry is skipped and counted; every entry commits its own resume position |
| Database unavailable | Job RETRYING with back-off 30 s, 1, 2 … 30 min; after 8 attempts FAILED + alert; a retry resumes after the last committed chunk |
| File not in the node's format, node removed, gzip limits | Job REJECTED with a reason code; nothing stored |
| Application crash / shutdown | Running jobs stop between chunks and are re-queued at start-up; interrupted claims are completed or undone; files in `processing/` without a job are taken again |
| Same content again for the same node | Upload `409 DUPLICATE_FILE`; folder delivery → DUPLICATE job, file to `duplicates/` |
| A longer copy of an earlier delivery | Continues after the earlier job's committed prefix (SHA-256 of the prefix) |

### 2.5 Jobs
* Statuses: CLAIMING, QUEUED, RUNNING, RETRYING, COMPLETED, FAILED, REJECTED, DUPLICATE. The database is the queue; `nib.ingestion.workers` threads (default 3), at most one running job per node.
* Uploads: bounded (`nib.ingestion.max-queued-uploads`, default 20; `503` when full), spool files owner-only and deleted when the job ends.
* Watcher: stability over two scans, routing by sub-folder or node file-name patterns, safety checks before the claim; per-node backlog snapshot for the status view and rules.
* Counters per job: lines read, bytes processed (exact), stored, filtered, skipped, redacted, future-dated, back-filled errors; attempts, next retry, related jobs (duplicate of, continues, retry of).
* Operator retry (`IngestionRetryService`): only FAILED or fixable REJECTED watcher jobs, only from their own archive inside a watch folder, re-inspected, as a new job pointing at the old one.

---

## 3. Correlation design

* Key: `transaction_id` (T24 FT reference preferred, else channel `TX-…`), unique and case-insensitive (column collation `utf8mb4_0900_ai_ci`; the Java maps use case-insensitive ordering to match).
* Hop identity: (node, service). A hop spans from its earliest to its latest entry, so out-of-order arrival yields the same result. Hops are ranked by their first entry; the node profile's pipeline order only breaks ties.
* Enrichment: empty trace fields (accounts, names, banks, amount, currency, IPS message ID) are filled from later entries; the channel is the earliest entry's channel (node profile). Response codes keep the decisive value (failure > success > first seen); the first reject reason is kept.
* Status (`TraceStatusEvaluator`, from stored evidence only): failure code → FAILED; success code → SUCCESS; an ERROR/CRITICAL hop → FAILED; a final hop (node profile) → SUCCESS (IN_PROGRESS while its code is pending); otherwise IN_PROGRESS. `TraceTimeoutService` turns IN_PROGRESS traces with nothing new for the time-out (arrival time) into TIMED_OUT; new evidence re-evaluates them. Only a trace that stalled while live (its last entry no older than the live window plus the node's delivery interval when it arrived) raises the `TIMEOUT:<node>` alert; traces from back-filled files are marked without an alert.
* Latency formulas: [TECHNICAL.md §4.4](TECHNICAL.md#44-correlation-and-latency).

---

## 4. Alerting and incident design

* **Log alerts:** a *live* ERROR / CRITICAL entry (time stamp no older than `nib.alerts.live-window-minutes` plus the node's delivery interval at arrival) whose own code is not a success raises HIGH / CRITICAL with rule key `LOG:<node>:<service>:<level>`, in the same transaction as the entry, PII-masked. Older (back-filled) failures are counted on the job and summarised by `BACKFILL:<job>` when it completes.
* **Node status:** a live CRITICAL degrades an ONLINE node (`status_source = AUTO`); `NodeStatusService` returns it to ONLINE after `nib.nodes.recovery-quiet-minutes`. An operator's status (MANUAL) is never changed automatically.
* **Rules** (every 60 s): burst (> 5 ERROR/CRITICAL on a node in 60 s), latency (> 3,500 ms, slowest hop's node), node status, global silence (no arrivals for N minutes; off by default), per-node SILENCE (no delivery for twice the expected interval), STUCK_FILE, DISK_LOW, TIMEOUT:<node>, INGESTION_FAILED / INGESTION_REJECTED. All go through `RuleAlertPublisher`: no new alert while an unacknowledged one with the same key exists or within the 15-minute cooldown.
* **E-mail** (`AlertingService`): multipart HTML + text, HTML-escaped and masked, subject without line breaks; result recorded on the alert (`email_dispatched`, `dispatch_error`). Optional automatic dispatch for rule-raised CRITICAL alerts.
* **Incidents:** created manually or by escalating an alert (once; the alert is acknowledged and linked). Status machine (enforced, 409 otherwise): OPEN ↔ INVESTIGATING; OPEN or INVESTIGATING → RESOLVED; RESOLVED → OPEN (reopen) or CLOSED; CLOSED terminal; same-state updates rejected. Assignment restricted to enabled users holding `ALERTS_MANAGE`. Notes are appended as `[timestamp - user] text`.

---

## 5. Security design

### 5.1 Authentication
* `POST /api/auth/login` checks the lockout state (per username and per client IP), then BCrypt.
* The JWT (HS384, issuer `nib-monitor`, unique ID, 24 h) identifies the user only.
* `JwtAuthenticationFilter` rejects malformed tokens, reloads the user with roles and permissions, and rejects tokens issued before the account's `credentials_updated_at` stamp, or for disabled or deleted accounts.
* `passwordChangeRequired` limits the session to the password-change endpoint (`403 PASSWORD_CHANGE_REQUIRED` elsewhere).

### 5.2 Authorisation
Permission authorities (`LOGS_VIEW`, …) and role authorities (`ROLE_ADMIN`, …) are checked with `@PreAuthorize` on every controller or method. Administrative safety rules: the last active administrator cannot be removed or disabled, users cannot disable or delete themselves, built-in roles cannot be deleted, and `ROLE_ADMIN`'s permissions cannot be reduced.

### 5.3 PII
* Masking in DTO factories (`LogEntryDTO`, `TransactionTraceDTO`, `AlertDTO`, `IncidentDTO`) and in CSV, e-mail and assistant output.
* Unmasking (`PiiAuditService`) validates the justification (10–500 characters), records the audit row with client IP (from `X-Forwarded-For` only when `NIB_FORWARD_HEADERS_STRATEGY=native` behind the trusted proxy), and returns only the requested record.
* Audit ledger: `@Immutable` entity, insert/select-only repository, MySQL triggers.
* Application logs pass a masking converter (phones and 10–16 digit account numbers) in messages and stack traces.

### 5.4 Secrets
`NIB_JWT_SECRET` (≥ 48 bytes) and `NIB_AES_MASTER_KEY` (64 hex characters) come from the environment. `ProductionSafetyValidator` runs before any connection is opened. It checks key formats in every profile; outside dev/test it also rejects the public development values, demo seeding, `ddl-auto` other than `validate`/`none`, and enabled Flyway clean. The SMTP password is additionally stored AES-256-GCM-encrypted in `system_configs`.

### 5.5 HTTP hardening
CSP (`default-src 'self'`, no inline scripts), `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, HSTS, `Permissions-Policy`. CORS is disabled (same origin) unless `NIB_CORS_ALLOWED_ORIGINS` is set. Non-GET requests outside `/api` are denied. Errors never include stack traces.

---

## 6. Search, paging and caching design

* `LogSearch.plan` turns the search text and *Search in* scope into one of: full-text (word prefixes), substring fallback, transaction-ID prefix, exact customer value, or identifier (prefix OR exact). See [TECHNICAL.md §5.1](TECHNICAL.md#51-log-search-persistencelogsearch).
* `fts_match(...)` is a Hibernate function: `MATCH … AGAINST … IN BOOLEAN MODE` on MySQL, a Java alias on H2.
* `LogEntryRepositoryImpl.findPageCapped` fetches the page, then counts by reading at most `cap + 1` keys.
* `TelemetryStatsService` and `TelemetryTrendService` results are cached for 5 s (Caffeine). Node counters are maintained by ingestion and reconciled every 10 minutes.

---

## 7. Frontend design

### 7.1 Structure

| Folder | Content |
| :--- | :--- |
| `api/client.js` | Axios instance, token header, 401 → session end, 403 `PASSWORD_CHANGE_REQUIRED` → change-password dialog, API wrappers |
| `auth/` | Session storage (token and non-sensitive profile only), permission helpers, password-policy mirror |
| `state/` | `SessionProvider`, `TelemetryProvider` (stats, servers; polls every 4 s while the tab is visible), preferences |
| `layout/` | App shell: grouped sidebar (collapsible, mobile drawer), top bar, `RequireAuth`, route guards |
| `pages/` | Overview, Logs, Transactions, Servers, Alerts, Incidents, Users & Roles, PII audit log, not-found / no-access |
| `components/` | Feature components (logs, incidents, ingestion, servers, users, charts) and UI primitives (`components/ui`) |

### 7.2 Behaviour
* Routes are lazy-loaded; navigation shows only the tabs the user's permissions allow, and a route guard blocks direct URLs.
* Lists are server-paged; table rows are memoised; the Logs search input is debounced (300 ms); out-of-order responses are discarded.
* Uploads show job progress by polling `GET /api/ingestion/jobs/{id}`; the Servers page lists recent jobs.
* Design system: CSS-variable tokens with light and dark themes; Nib Brown `#6B3410` primary; Inter variable font.

---

## 8. Non-functional design summary

| Concern | Design |
| :--- | :--- |
| Throughput | Chunked transactions, multi-row INSERT batches (pooled keys), one correlation query per chunk, atomic counter updates |
| Query latency | Composite and FULLTEXT indexes, capped counts, 5 s aggregate cache, batch fetching of hops |
| Memory | Streaming reads; at most one chunk in memory per worker |
| Resilience | Exactly-once resume, retries, per-line isolation, systemd restart |
| Auditability | Security audit log (logins, lockouts, unmasking, exports, PII look-ups, uploads, administration, retention runs); append-only PII ledger |
| Observability | `/actuator/health` (db, disk, watcher folders, ingestion), rolling application and security-audit logs |
| Maintainability | Flyway migrations with H2 mirrors, ≥ 70 % service-layer coverage gate, ESLint |
