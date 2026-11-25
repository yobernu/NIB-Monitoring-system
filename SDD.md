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
    participant Src as Upload request / watcher
    participant Job as IngestionJobService
    participant Ing as LogIngestionService
    participant W as IngestionChunkWriter (1 tx per chunk)
    participant DB as MySQL
    Src->>Job: file (spooled / claimed), checksum
    Job->>DB: ingestion_jobs row (QUEUED/RUNNING)
    Job->>Ing: ingest(reader, resume point)
    loop every 500 parsed lines
        Ing->>Ing: sanitise, filter noise, parse
        Ing->>W: chunk + absolute position
        W->>DB: INSERT logs (batched) / correlate / alerts / node counters / job progress
        DB-->>W: commit
    end
    Job->>DB: COMPLETED or FAILED
```

### 2.2 Line handling
1. Decode as UTF-8 (malformed bytes replaced); strip a byte-order mark and control characters.
2. Blank → ignored. Infrastructure noise → *filtered*. No parser accepts it → *skipped*.
3. Values are clipped to their column sizes (`PreparedLine`); text fields to 16,000 characters.

### 2.3 Noise filter
`isInfrastructureNoise` drops ORM/EF Core diagnostics, .NET stack frames, SQL statements recognised structurally (for example `UPDATE <table> SET`, `SELECT <columns> … FROM`) and SQL fragments starting a line (`FROM`, `WHERE`, `JOIN`, …). A business message that merely contains "update" or "select" is kept.

### 2.4 Failure handling

| Situation | Behaviour |
| :--- | :--- |
| Lock wait, deadlock, concurrent trace creation | Chunk retried (3 attempts, short back-off) |
| A line the database rejects | Chunk retried line by line; the bad line is skipped and counted; every line commits its own resume position |
| Database unavailable | Job FAILED with a message; resubmitting the file continues from the last committed line |
| Application shutdown | Worker stops between chunks; job stays RUNNING and resumes after restart |
| Same file again for the same node | Upload `409 DUPLICATE_FILE`; watcher archives it as `DUPLICATE_*` |

### 2.5 Jobs
* Uploads: bounded queue (`nib.ingestion.max-queued-uploads`, default 20; `503` when full), single worker thread by default, spool files owner-only and deleted after the job.
* Watcher: one pass at a time (fixed delay); interrupted claimed files are resumed first on the next pass.
* Counters per job: `lines_read`, `ingested`, `filtered`, `skipped`, `processed_bytes`, progress percentage (bytes).

---

## 3. Correlation design

* Key: `transaction_id`, unique and case-insensitive (column collation `utf8mb4_0900_ai_ci`; the Java maps use case-insensitive ordering to match).
* Hop identity: (node, service). A hop spans from its earliest to its latest line, so out-of-order arrival yields the same result.
* Enrichment: empty trace fields (accounts, names, banks, amount, IPS message ID) are filled from later lines; the execution status is always updated.
* Status: FAILED on ERROR/CRITICAL or `RJCT`; SUCCESS on `ACSC`/`SETTLED` or when a terminal node (T24, EthSwitch) reports without failure; otherwise IN_PROGRESS.
* Latency formulas: [TECHNICAL.md §4.4](TECHNICAL.md#44-correlation-and-latency).
* Hop order numbers (1 SuperApp, 2 WSO2, 3 EthSwitch, 4 T24, otherwise next) are labels only; latency uses timestamps.

---

## 4. Alerting and incident design

* **Per-line alerts:** ERROR → HIGH, CRITICAL → CRITICAL, created in the same transaction as the line, description PII-masked.
* **Rules engine** (`AlertRuleService`, every 60 s): burst (> 5 ERROR/CRITICAL on a node in 60 s; CRITICAL at twice the threshold), latency (trace > 3,500 ms, attributed to the slowest hop's node), node status (DEGRADED → HIGH, OFFLINE → CRITICAL), silence (no lines for N minutes; off by default). Each alert carries a rule key; a new alert is not raised while an unacknowledged alert with the same key exists or within the 15-minute cooldown.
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
