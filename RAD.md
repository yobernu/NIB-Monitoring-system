# Requirements Analysis Document (RAD)
## NiB Monitor — Log Monitoring & Transaction Correlation System

| Property | Value |
| :--- | :--- |
| Document | Requirements Analysis Document — NiB Monitor |
| System version | 1.0.0 (`backend/pom.xml`) |
| Status | **Pre-production — pending UAT sign-off** |
| Target platform | Java 21, Spring Boot 3.3.4, MySQL 8.0, React 18 |
| Classification | Internal Restricted — Nib International Bank (S.C.) |
| Related documents | [SDD.md](SDD.md), [ARCHITECTURE.md](ARCHITECTURE.md), [TECHNICAL.md](TECHNICAL.md), [docs/UAT_PLAN.md](docs/UAT_PLAN.md), [docs/SECURITY_REVIEW.md](docs/SECURITY_REVIEW.md) |

This document lists what NiB Monitor must do and, for every requirement, **what the current code actually does**. Status values:

| Status | Meaning |
| :--- | :--- |
| Implemented | Built and covered by automated tests; awaiting UAT |
| Changed | Built, but deliberately different from the original wording (reason given) |
| Partial | Partly built; the gap is stated |
| Not implemented | Open item |
| Deployment | Cannot be met by code alone; depends on infrastructure and operations |

---

## 1. Scope

### 1.1 Problem
Logs of the payment path (channel gateway, ESB, national switch gateway, core banking) live on separate servers in incompatible formats. Tracing one failed transfer means searching each server by hand; raw logs contain customer account and phone numbers; and infrastructure noise (ORM chatter, stack frames) hides business failures.

### 1.2 Objectives
- Ingest the logs of the monitored nodes (watched folders and operator uploads) and parse their formats.
- Correlate lines that share a transaction ID into a multi-hop trace with measured latencies.
- Mask customer PII everywhere by default; allow audited, justified unmasking only to authorised staff.
- Raise alerts from error events and threshold rules; track incidents to resolution; notify the operations desk by e-mail.
- Give operations a web console with role-based access, export, and a rule-based operations assistant.

### 1.3 Monitored topology
The four nodes below are registered at first start; administrators can add, edit and remove nodes.

| Node name | Display name | Log format | Function |
| :--- | :--- | :--- | :--- |
| `nib-superapp-srv01` | Nib SuperApp API Gateway | `PIPE_DELIMITED` | Channel ingress |
| `nib-wso2-esb01` | Nib WSO2 Enterprise Service Bus | `XML_BRACKETED` | ESB mediation |
| `nib-ethswitch-gw01` | Nib EthSwitch IPS Gateway | `XML_BRACKETED` | National switch |
| `nib-t24-core01` | Nib Temenos T24 Core Banking | `STRUCTURED_TEXT` | Core ledger |

### 1.4 Out of scope
Real-time streaming from the nodes (files are collected by folder drop or upload), machine-learning analytics, and an LLM-based assistant.

---

## 2. Personas and roles

Access is permission-based. Built-in roles and their permissions (seeded at first start; administrators can create further roles):

| Role | Persona | Permissions |
| :--- | :--- | :--- |
| `ROLE_OPERATOR` | NOC / integration operations engineer | `LOGS_VIEW`, `LOGS_EXPORT`, `SERVERS_MANAGE`, `ALERTS_MANAGE`, `CHAT_ACCESS` |
| `ROLE_ADMIN` | System and security administrator | all six permissions, plus user, role, node and retention administration |
| `ROLE_AUDITOR` | Compliance and risk auditor | `LOGS_VIEW`, `PII_DECRYPT` |
| `ROLE_SUPPORT` | Customer support / incident desk | `LOGS_VIEW`, `CHAT_ACCESS` |

| Permission | Grants |
| :--- | :--- |
| `LOGS_VIEW` | Overview, Logs, Transactions, Servers pages and their read APIs |
| `LOGS_EXPORT` | CSV export of logs |
| `SERVERS_MANAGE` | Log upload, ingestion job view, node status override, node metrics push, live simulation (when enabled) |
| `ALERTS_MANAGE` | Alerts and Incidents pages: acknowledge, escalate, e-mail, incident workflow |
| `PII_DECRYPT` | Audited unmasking and the PII audit log page |
| `CHAT_ACCESS` | Operations assistant |

No demo or default credentials exist in production. The first administrator is created from `NIB_BOOTSTRAP_ADMIN_*` environment variables and must change the password at first login (see [docs/GO_LIVE_RUNBOOK.md](docs/GO_LIVE_RUNBOOK.md)).

---

## 3. Functional requirements

### FR-1 Log ingestion

| ID | Requirement | Status | Implementation |
| :--- | :--- | :--- | :--- |
| FR-1.1 | Automatically ingest log files dropped into watched folders and archive them. | Implemented (changed) | Folder watcher over `NIB_LOG_WATCHER_DIRS` (every 3 s). Files are routed to a node by sub-folder (`<watch>/<node>/…`, up to 4 levels) or, for flat files, by the node's file-name patterns; a file no node or several nodes claim is **rejected**, never attributed to a default node. A file is taken once size and modification time stop changing; `*.part`/`*.tmp`/dot files are left alone. Accepted: `.log`/`.txt`/`.csv`, rotated names and `.gz`. Refused with a reason (job status REJECTED, file moved to `rejected/`): links, hard links, binary, empty or oversized files, archives, decompression bombs, files not in the node's format. Same content again → DUPLICATE job (`duplicates/`); a grown copy of an earlier delivery continues after the content already stored. Jobs run on a database-backed queue (≤ 1 per node), retry transient database errors with back-off and resume after a crash; outcomes are archived per node as `processed\|failed\|rejected\|duplicates/<node>/<job>_<name>`. Operators follow and retry jobs on the **Ingestion** page. |
| FR-1.2 | Operators can upload a log file for a node. | Implemented (changed) | `POST /api/logs/upload` (`SERVERS_MANAGE`), `.log`/`.txt`, ≤ 50 MB, **for a named node** (`serverName` required; the node is never guessed from the file name). Asynchronous: the file is copied to a private spool folder and the call returns `202` with a job ID. The same content is refused for the same node (`409 DUPLICATE_FILE`); a full queue returns `503 INGESTION_QUEUE_FULL`; a file in another format than the node's is REJECTED (`FORMAT_MISMATCH`) before anything is stored. |
| FR-1.3 | Parse the node formats. | Implemented | One parser per node format, chosen by the node's registered format only — no cross-format fallback: pipe-delimited (SuperApp, NiB and NLog layouts), bracketed with XML/JSON payloads (WSO2 Carbon, EthSwitch), structured text (T24). Multi-line entries (stack traces, pretty-printed ISO 20022 / JSON) are assembled first. Business fields come from the whole entry (FT reference preferred, response codes, ISO 20022 reject reasons). Entries that cannot be read are **skipped and counted** with a reason; a time stamp is never replaced by "now". Secrets (passwords, PINs, OTPs, tokens, Authorization headers) are redacted before parsing and counted. The T24 grammar must be signed off on an anonymised production sample before go-live. |
| FR-1.4 | Drop infrastructure noise. | Implemented (changed) | Decided per entry on level, logger and first message line: framework loggers (EF Core, ASP.NET Core, Microsoft.Extensions, System.Net.Http, LinqToDB) and structural SQL / ORM chatter below WARN are filtered; **WARN and worse are never dropped**. Optional per-node minimum level (e.g. drop DEBUG). Stack frames stay with their entry (exception details). Filtered entries are counted per job. |

### FR-2 Transaction correlation

| ID | Requirement | Status | Implementation |
| :--- | :--- | :--- | :--- |
| FR-2.1 | Correlate lines across nodes by transaction ID. | Implemented | `TransactionCorrelationService.correlateAll` — one trace per transaction reference (T24 FT reference such as `FT26208HRF1H`, or channel `TX-…`; case-insensitive, unique index), one hop per node + service. |
| FR-2.2 | Per-hop and end-to-end latency. | Implemented | Derived from log timestamps only (converted from each node's time zone): hops ranked by their first entry (the node's position in the payment path only breaks ties); first hop = its own processing time; later hops = time since the previous hop started; total = first to last entry. No defaults, floors or invented times. |
| FR-2.3 | Transactions view with search, status filter and hop timeline. | Implemented | Transactions page and detail dialog; `GET /api/transactions`, `/{txId}`, `/{txId}/logs`. Search by reference prefix, IPS message ID, bank code, or exact account / phone (audited as a PII look-up). |
| FR-2.4 | Transaction outcome. | Implemented | Decided from all stored evidence, independent of arrival order: an explicit failure code (ISO 8583 decline, ISO 20022 RJCT / reason) → FAILED; an explicit success code (00, ACSC…) → SUCCESS — a channel that logs a successful payment at ERROR level is classified by its code; an ERROR hop → FAILED; a final hop (core or switch) → SUCCESS; otherwise IN_PROGRESS. IN_PROGRESS with nothing new for the configured transaction time-out (Settings → Transactions & nodes, 15 min) becomes **TIMED_OUT** (one alert per node it stalled after) and returns to IN_PROGRESS if more hops arrive. Response codes and reject reasons are shown on the trace and its hops. |

### FR-3 Business filtering

| ID | Requirement | Status | Implementation |
| :--- | :--- | :--- | :--- |
| FR-3.1 | "Business transactions only" toggle. | Implemented | `businessOnly=true`: transaction ID not null, not blank, not `N/A`. |
| FR-3.2 | Verify 7000-series customer accounts. | Implemented | `NibAccounts`: a Nib customer account is a 12-digit number starting with 7000. "Business transactions only" shows lines with a transaction ID **and** such an account (index range on `account_number`); every log in the API carries `customerAccountVerified`, shown as a badge in the log details. Covered by `NibAccountsTest`, `LogApiTest.businessOnlyRequires7000SeriesAccount`. The business owner confirms the rule in UAT. |
| FR-3.3 | Mode filter ALL / ONLINE / HISTORY. | Implemented (changed) | `isOnline` filter. The mode says **how the entry arrived**: ONLINE when its time stamp was no older than the *Live window* plus the node's expected delivery interval at the moment its file arrived (the same judgement that decides whether it alerts, FR-6.1), HISTORY when it was already old — a back-filled archive, an upload of saved data, or a file delivered into the node's `history/` folder, which is always HISTORY. Development sample data stays HISTORY. Earlier releases marked everything the watcher and the upload endpoint stored as ONLINE, which left HISTORY empty outside development; `V8__log_online_from_live_window` re-classifies stored rows. |

### FR-4 PII protection

| ID | Requirement | Status | Implementation |
| :--- | :--- | :--- | :--- |
| FR-4.1 | Mask account and phone numbers by default everywhere. | Implemented | `PiiMasker`: structured fields (`7000****5678`, `+2519****3344`) and free text (messages, raw lines, exceptions, alert and incident text, assistant replies, CSV, e-mails). |
| FR-4.2 | Only `PII_DECRYPT` holders may unmask. | Implemented | `POST /api/logs/{id}/unmask` requires `PII_DECRYPT` (Admin, Auditor). |
| FR-4.3 | Business justification required. | Implemented | 10–500 characters, enforced by the API and the unmask dialog. |
| FR-4.4 | Immutable audit of every unmask. | Implemented | `pii_audit_logs` (operator, time, client IP, record, masked data, justification). Insert-only in the application; MySQL triggers reject `UPDATE`/`DELETE` (migration V2). Viewable on the PII audit log page / `GET /api/audit/pii` with operator, record and date filters. Never purged by retention. |

### FR-5 CSV export

| ID | Requirement | Status | Implementation |
| :--- | :--- | :--- | :--- |
| FR-5.1–5.3 | Export the filtered log view as RFC 4180 CSV with UTF-8 BOM, file `nib_monitor_logs.csv`, fixed columns. | Implemented (changed) | Generated server-side: `GET /api/logs/export` (`LOGS_EXPORT`) with the same filters as the list. PII masked, spreadsheet formulas neutralised, capped at the configured export limit (Settings → Logs & export, 10,000 rows) with `X-Export-Truncated`, every export written to the security audit log. |

### FR-6 Alerting and incidents

| ID | Requirement | Status | Implementation |
| :--- | :--- | :--- | :--- |
| FR-6.1 | Detect anomalies and raise alerts. | Implemented (changed) | **Live** ERROR/CRITICAL entries (no older than 15 min plus the node's delivery interval at arrival) raise one alert per node, service and level while it is open (an entry whose own code says success is not a failure). Errors in back-filled files are counted and summarised by one alert per ingestion job. Rules every 60 s: more than 5 ERROR/CRITICAL entries on a node within 60 s, latency above 3,500 ms, node DEGRADED/OFFLINE, nodes silent for twice their expected delivery interval, stuck deliveries, low disk, timed-out live transactions (historical transactions from back-filled files are marked *Timed out* without an alert); failed and rejected deliveries alert when they happen. Alerts with the same rule key are not repeated while open or within the 15-minute cooldown. Severity scale `LOW / MEDIUM / HIGH / CRITICAL`. |
| FR-6.2 | Paginated alerts with filters. | Implemented | `GET /api/alerts` (severity, acknowledged state, search). |
| FR-6.3 | Acknowledge alerts. | Implemented | `POST /api/alerts/{id}/acknowledge`; the unacknowledged count drives the sidebar badge. |
| FR-6.4 | Escalate to incidents; e-mail the operations desk. | Implemented | Incidents: OPEN → INVESTIGATING → RESOLVED → CLOSED (reopen allowed until CLOSED), assignment to staff with `ALERTS_MANAGE`, timestamped notes; an alert can be escalated once. E-mail through the bank SMTP relay when an administrator has switched it on (Settings → Alert e-mail); when disabled or failing the response says so (`dispatched: false`) and nothing is faked. |

### FR-7 Infrastructure monitoring

| ID | Requirement | Status | Implementation |
| :--- | :--- | :--- | :--- |
| FR-7.1 | Node health, addresses, CPU/memory, log counts. | Implemented | Servers page. CPU / memory / disk are pushed by `deploy/node-metrics-agent.sh` (`PUT /api/servers/{name}/metrics`). A live CRITICAL entry degrades an ONLINE node automatically; it returns to ONLINE after 30 quiet minutes. A status set by an operator is never changed automatically. Log counters are kept per node and reconciled every 10 minutes. Administrators add, edit and delete nodes and set their ingestion profile (format, file-name patterns, time zone, minimum level, expected delivery interval, channel, position in the payment path, final hop); a new node gets its drop folder. |
| FR-7.2 | Dashboard headline figures. | Changed | The scrolling tickers were replaced by the Overview page: KPI cards, log-level and transaction trend charts (24 h / 7 d / 30 d), infrastructure health, refreshed every 4 s while the tab is visible. |
| FR-7.3 | On-demand pipeline self-test (simulation). | Implemented (restricted) | `POST /api/logs/simulate` (`SERVERS_MANAGE`) injects a 3-hop synthetic transaction. Disabled unless `NIB_SIMULATION_ENABLED=true`; must stay disabled in production because it mixes synthetic data into production telemetry. |

### FR-8 Operations assistant

| ID | Requirement | Status | Implementation |
| :--- | :--- | :--- | :--- |
| FR-8.1 | Assistant drawer in the console. | Implemented | Requires `CHAT_ACCESS`. |
| FR-8.2 | Answer operational questions. | Implemented (changed) | **Rule-based** keyword intents over live data — transaction trace, server status, recent errors (per node), latency, alerts, open incidents, statistics, ISO 8583 / ISO 20022 response-code explanations, help; other questions run a masked full-text log search. Each intent follows the API's permissions (alerts and incidents need `ALERTS_MANAGE`, logs and traces `LOGS_VIEW`); otherwise the reply says the permission is missing. It is not an AI/LLM and does not invent answers. Replies are PII-masked. |

---

## 4. Non-functional requirements

| ID | Requirement | Status | Notes |
| :--- | :--- | :--- | :--- |
| NFR-1.1 | Secrets at rest encrypted with AES-256-GCM. | Implemented | Used for the SMTP password in `system_configs`. Telemetry rows are not encrypted by the application: use MySQL / volume encryption. Keys come from the environment only; the application refuses to start with missing, malformed or public development secrets. |
| NFR-1.2 | Stateless JWT, HMAC-SHA384, 24 h. | Implemented | Fixed issuer, unique token ID, strict format checks. Logout, password change/reset and account disable revoke every earlier token. Authorities are re-read from the database on each request. |
| NFR-1.3 | Method-level RBAC on every endpoint. | Implemented | `/api/**` requires authentication; each controller/method has `@PreAuthorize`. Verified per role by `SecurityAuthorizationTest`. |
| NFR-1.4 | No unmasked PII in browser storage, unauthorised views or error responses. | Implemented | Browser storage holds only the token and a non-sensitive profile. Errors use a uniform JSON body without stack traces. |
| — | Login protection and password policy (added). | Implemented | 5 failed attempts per account in 15 min lock it for 15 min (50 per client IP); passwords 12–128 characters with upper, lower, digit and symbol, not containing the username; forced change for bootstrap and previously published passwords. |
| NFR-2.1 | Ingest more than 1,000,000 lines without memory starvation. | Implemented — verified on MySQL 8.0 | Streaming, chunked ingestion (500 lines per transaction, multi-row INSERT batches). `IngestionLoadTest`: 1,000,000 lines (952,380 stored) in 1,013 s with a peak JVM heap of 214 MB, on a laptop MySQL with the default 128 MB buffer pool (2,400 lines/s at 100,000 lines). Repeat on the UAT database server. |
| NFR-2.2 | Paged `/api/logs` and `/api/alerts` p95 ≤ 250 ms. | Implemented — verified at 1,000,000 lines | Composite indexes, FULLTEXT search, totals counted up to 10,000 (`totalCapped`), 5 s shared cache for dashboard aggregates. Measured p95: log pages and filters 6–36 ms, alerts 11 ms, transaction-ID prefix 10 ms, exact account 6 ms, rare full-text word 126 ms. Known exception: a full-text word present in ~25 % of all lines takes p95 2.8 s (all matches are sorted by time); queries over 10 s are stopped with `422 SEARCH_TOO_BROAD`. |
| NFR-2.3 | No UI lag. | Implemented | Server-side paging (20–25 rows), memoised table rows, 300 ms search debounce, polling only while the tab is visible. |
| NFR-2.4 | HikariCP pool max 15, min idle 3. | Implemented | `application.yml`. |
| NFR-3.1 | 99.9 % availability in banking hours. | Deployment | One application instance per database under systemd with automatic restart (the ingestion queue and watcher assume a single instance); availability depends on the host, MySQL and network. |
| NFR-3.2 | Atomic file handling in the watcher. | Implemented | A job row is written before an atomic, never-overwriting move into `processing/<node>/`; outcomes are moved to `processed\|failed\|rejected\|duplicates/<node>/`. Crash recovery completes or undoes interrupted claims and takes orphaned files again, so every file is owned by exactly one job. Content SHA-256 de-duplication under a per-node lock. |
| NFR-3.3 | Malformed lines must not abort a batch. | Implemented (changed) | Unreadable entries are skipped and counted with a reason (not stored as "generic" entries); a file not in its node's format is rejected before anything is stored. An entry the database rejects is isolated: its chunk is retried entry by entry. Progress is committed at exact byte offsets of entry boundaries, so a resumed job neither loses nor repeats an entry. |
| NFR-3.4 | Resynchronise auto-increment counters at start-up. | Superseded | Removed. The schema is managed by Flyway; high-volume tables use pooled key blocks. Start-up runs no DDL. |
| NFR-4.1 | Single self-contained JAR. | Implemented | `mvn clean package` builds the React UI and embeds it in the JAR. |
| NFR-4.2 | Browser-only client. | Implemented | Chromium-based browsers and Firefox. |
| NFR-4.3 | Java 21. | Implemented | |
| — | Data retention (added). | Implemented (opt-in) | Nightly purge of logs, traces and acknowledged un-escalated alerts older than configured ages; PII audit, incidents and users are never purged. |

---

## 5. Use cases

Step-by-step test scripts for each use case and persona are in [docs/UAT_PLAN.md](docs/UAT_PLAN.md).

### UC-01 End-to-end transaction triage — Implemented
**Actor:** Operator. **Trigger:** a customer reports a failed transfer with a transaction ID.
1. Logs page → *Search in: Transaction ID* (or Auto) → enter the ID.
2. Open the transaction from a log row (or Transactions page → search) to see the hop timeline, per-hop latency, status and failure reason.
3. Inspect the correlated log lines; customer data stays masked.

### UC-02 Audited PII unmasking for a dispute — Implemented
**Actor:** Auditor or Admin.
1. Logs page → find the line → *Unmask customer PII*.
2. Enter a justification of at least 10 characters (e.g. the dispute ticket number) and confirm.
3. The clear values are shown once; an entry appears on the PII audit log page with operator, time, IP, record and justification. Users without `PII_DECRYPT` never see the action, and the API refuses them.

### UC-03 Log file ingestion — Implemented (asynchronous)
**Actor:** Operator (upload) / system (folder deliveries).
1. Overview → *Upload log* (or a node card on the Servers page) → choose the node and the file. The node must be chosen; it is never guessed.
2. The dialog follows the job: queued → running (progress %) → completed, with stored / filtered / skipped counts; a file in another format is reported as rejected with the reason. The dialog may be closed; the job continues.
3. Files delivered to the watch folders (one sub-folder per node, or flat with a node file-name pattern) are processed the same way without operator action. The **Ingestion** page shows each node's deliveries, waiting files, failures and rejections; a failed or fixable rejected file can be retried (for an unattributed file the operator chooses the node).
4. The same content is never stored twice: re-deliveries become duplicates, and a grown copy of a log continues after what was already stored.

### UC-04 Alert triage, acknowledgement and escalation — Implemented
**Actor:** Operator.
1. Alerts page → filter by severity / state.
2. *Acknowledge*, *Escalate to incident* (once per alert; the alert then links to the incident) or *E-mail* the operations desk (the result is shown honestly).
3. Incidents page → assign, add notes, move through Investigating → Resolved → Closed.

### UC-05 Assistant queries — Implemented (rule-based)
**Actor:** Operator or Support.
1. Open the assistant; use a quick prompt or type e.g. "trace TX-…", "show server status", "explain code 51".
2. The reply is built from live data with PII masked; unsupported questions return help text.

### UC-06 Log export — Implemented
**Actor:** Operator or Admin.
1. Logs page → set filters → *Export CSV*.
2. `nib_monitor_logs.csv` downloads with masked PII; a capped export is reported. The export is recorded in the security audit log.

---

## 6. Data model

The schema is defined by Flyway migrations in `backend/src/main/resources/db/migration/mysql` (`V1__baseline`, `V1_1__upgrade_pre_flyway_schema`, `V2__performance_ingestion_jobs_integrity`). Main tables:

| Table | Content |
| :--- | :--- |
| `logs` | Parsed log lines (level, node, service, transaction ID, customer fields, message, raw line, online flag) |
| `transaction_traces` / `transaction_hops` | One trace per transaction ID; one hop per node/service with timestamps and latency |
| `alerts` | Alerts (severity, rule key, acknowledgement, e-mail result, incident link) |
| `incidents` | Incident records with status, assignment and notes |
| `servers` | Monitored nodes, status, counters, CPU/memory/disk |
| `users`, `roles`, `permissions`, `user_roles`, `role_permissions` | Accounts and RBAC |
| `pii_audit_logs` | Append-only unmask audit (protected by triggers) |
| `system_configs` | Encrypted configuration values |
| `ingestion_jobs` | Upload and watcher jobs with checksum, progress and counters |
| `id_generators` | Pooled key blocks for batched inserts |

Column-level detail: [TECHNICAL.md](TECHNICAL.md#3-database-schema).

---

## 7. Traceability and acceptance

| Requirement | Verified by (automated) |
| :--- | :--- |
| FR-1.1 | `FolderIngestionTest`, `NodeRouterTest`, `WatchFilePolicyTest`, `FileStabilityTrackerTest`, `FileInspectorTest`, `IngestionApiTest` |
| FR-1.2 | `LogApiTest` (Upload, Jobs), `IngestionApiTest` |
| FR-1.3 | `PipeDelimitedParserTest`, `XmlBracketedParserTest`, `T24LogParserTest`, `PayloadFieldExtractorTest`, `LogParserRegistryTest`, `EntryStreamTest`, `SecretRedactorTest`, `LogTimestampsTest` |
| FR-1.4 | `InfrastructureNoiseFilterTest`, `EntryStreamTest` |
| FR-2.1–2.4 | `TransactionApiTest`, `CorrelationRulesTest`, `TraceStatusEvaluatorTest`, `AlertRulesAndLatencyTest`, `IngestionPipelineTest` |
| FR-3.1 / 3.3 | `LogApiTest` (Viewer) |
| FR-4.1–4.4 | `PiiProtectionTest`, `PiiMaskingTest`, `PiiMaskerTest`, `ExportAuditAndAssistantTest`, `MySqlCompatibilityTest` (triggers) |
| FR-5 | `ExportAuditAndAssistantTest`, `LogSearchApiTest` |
| FR-6 | `AlertApiTest`, `AlertRulesAndLatencyTest`, `LiveAndBackfillAlertingTest`, `IngestionApiTest` (rules), `IncidentWorkflowTest`, `EmailDispatchTest` |
| FR-7 | `AdministrationApiTest`, `OperationsDefaultsTest`, `SimulationDisabledTest` |
| FR-8 | `AssistantTest`, `ExportAuditAndAssistantTest` |
| NFR-1.x | `SecurityAuthorizationTest`, `AuthApiTest`, `PasswordAndSessionTest`, `JwtTokenProviderTest`, `LoginAttemptServiceTest`, `PasswordPolicyTest`, `HttpHardeningTest`, `ProductionSafetyValidatorTest`, `EncryptionServiceTest` |
| NFR-2.x | `IngestionLoadTest` (MySQL, opt-in), `IngestionPipelineTest`, `RetentionAndCachingTest` |
| NFR-3.x | `IngestionPipelineTest`, `FolderIngestionTest`, `IngestionJobRunnerTest`, `ByteLineReaderTest`, `LogEntryAssemblerTest` |

**Acceptance.** The system is accepted for production when:
1. `mvn verify` (backend, including the coverage gate) and `npm test` / `npm run lint` (frontend) pass on the release commit;
2. `MySqlCompatibilityTest` and `IngestionLoadTest` pass on the production-like MySQL server, with results attached;
3. every UAT script in [docs/UAT_PLAN.md](docs/UAT_PLAN.md) passes and is signed off per persona;
4. the security checklist in [docs/SECURITY_REVIEW.md](docs/SECURITY_REVIEW.md) is completed by the bank's security team;
5. the business owner confirms the FR-3.2 account rule (12-digit 7000-series) and accepts the known full-text search exception under NFR-2.2.
