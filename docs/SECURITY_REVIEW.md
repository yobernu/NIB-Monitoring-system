# Security Review Checklist — NiB Monitor 1.0.0

Audience: the bank's information security team, internal audit and the application owner.

**How to use.** "Automated evidence" names the test that verifies the control on every build (`mvn verify` in `backend/`, `npm test` in `frontend/`; MySQL-only suites as noted). The reviewer re-runs the tests on the release commit, attaches the reports, and performs the manual checks. Tick **Reviewer** only after you have verified the item yourself. Nothing in this document is pre-approved.

Test classes are under `backend/src/test/java/com/nibbank/monitor/` (`api/`, `security/`, `service/`, `util/`, `config/`, `persistence/`, `mysql/`) and `frontend/src/**/*.test.*`.

---

## 1. RBAC matrix (endpoint × role)

Expected result per role: ✓ allowed, ✗ `403`. Every `/api/**` request without a valid token: `401`.

| Endpoint group | Operator | Admin | Auditor | Support |
| :--- | :---: | :---: | :---: | :---: |
| `GET /api/logs`, `/api/logs/{id}`, `/stats*`, `/api/transactions/**`, `GET /api/servers/**` | ✓ | ✓ | ✓ | ✓ |
| `GET /api/logs/export` | ✓ | ✓ | ✗ | ✗ |
| `POST /api/logs/upload`, `/api/ingestion/jobs/**`, `POST /api/servers/{n}/status`, `PUT /api/servers/{n}/metrics`, `POST /api/logs/simulate` | ✓ | ✓ | ✗ | ✗ |
| `POST/PUT/DELETE /api/servers[/{n}]` (node admin) | ✗ | ✓ | ✗ | ✗ |
| `/api/alerts/**`, `/api/incidents/**` | ✓ | ✓ | ✗ | ✗ |
| `POST /api/logs/{id}/unmask`, `GET /api/audit/pii` | ✗ | ✓ | ✓ | ✗ |
| `POST /api/chat` | ✓ | ✓ | ✗ | ✓ |
| `/api/users/**`, `/api/roles/**`, `/api/admin/retention/**` | ✗ | ✓ | ✗ | ✗ |
| `/actuator/health` details | ✗ | ✓ | ✗ | ✗ |

| # | Check | Automated evidence | Reviewer |
| :--- | :--- | :--- | :---: |
| 1.1 | Anonymous access to every API endpoint is rejected | `EndpointInventoryTest` (enumerates every registered `/api` mapping: 401 without a token, explicit `@PreAuthorize` on each), `SecurityAuthorizationTest.anonymousIsRejected`, `invalidTokenIsTreatedAsAnonymous` | [ ] |
| 1.2 | Each role gets exactly the matrix above | `SecurityAuthorizationTest`, `AuthApiTest` (personas), `PiiProtectionTest`, `IncidentWorkflowTest.incidentsRequireAlertsManage`, `ExportAuditAndAssistantTest.exportRequiresLogsExport`, `LogApiTest.Jobs.validationAndAccessControl`, `RetentionAndCachingTest.retentionIsAdminOnly`, `AdministrationApiTest` | [ ] |
| 1.3 | Privilege escalation: non-admin cannot grant roles, disable the admin or list users | `SecurityAuthorizationTest` (escalation, disable admin, staff directory) | [ ] |
| 1.4 | Role and permission changes take effect on existing sessions | `PasswordAndSessionTest.roleChangeTakesEffectImmediately`, `JwtTokenProviderTest` (no authorities in tokens) | [ ] |
| 1.5 | Admin guard rails: no self-disable/delete, last admin protected, built-in roles protected, ROLE_ADMIN permissions locked | `UserApiTest`, `AdministrationApiTest` | [ ] |
| 1.6 | UI hides what the role may not do; direct URLs to forbidden pages show "no access" | `frontend/src/auth/auth.test.js`, `layout/Shell.test.jsx`, `App.test.jsx` | [ ] |
| 1.7 | **Manual pen-test:** repeat the matrix with a proxy (e.g. Burp) on the UAT system, including IDs of other users' records and HTTP verb tampering | — | [ ] |

## 2. Authentication and session

| # | Check | Automated evidence | Reviewer |
| :--- | :--- | :--- | :---: |
| 2.1 | Passwords stored with BCrypt (cost 12) | `UserApiTest` (create stores a BCrypt hash) | [ ] |
| 2.2 | Password policy: 12–128 chars, upper, lower, digit, symbol, not containing the username; enforced in API and UI | `PasswordPolicyTest`, `UserApiTest`, `ChangePasswordDialog.test.jsx` | [ ] |
| 2.3 | Lockout: 5 failures per account / 15 min, 50 per IP; `429`; no user enumeration | `LoginAttemptServiceTest`, `AuthApiTest` (401 vs 403, no enumeration) | [ ] |
| 2.4 | Forced password change for new, reset and bootstrap accounts; only the change-password call works until done | `PasswordAndSessionTest.forcedPasswordChangeFlow`, `UserApiTest` | [ ] |
| 2.5 | JWT HS384, 24 h expiry, issuer checked, tampered/`alg=none`/non-canonical tokens rejected, key ≥ 384 bits | `JwtTokenProviderTest` | [ ] |
| 2.6 | Logout, password change/reset and disabling revoke all earlier tokens | `PasswordAndSessionTest.logoutRevokesTokens`, `SecurityAuthorizationTest` (disabled account), `UserApiTest` (reset) | [ ] |
| 2.7 | Soft-deleted accounts cannot sign in; username never reused | `AdministrationApiTest` (soft delete) | [ ] |
| 2.8 | Token kept in browser `localStorage` (no PII stored); XSS exposure mitigated by CSP and no raw HTML rendering | `frontend/src/test/codebase.test.js` | [ ] |
| 2.9 | **Manual:** session handling with two browsers; token replay after logout; brute force through the proxy | — | [ ] |

## 3. Customer data (PII)

| # | Check | Automated evidence | Reviewer |
| :--- | :--- | :--- | :---: |
| 3.1 | Account and phone numbers masked in list/detail APIs, free text (message, raw line, exception), transactions, alerts, incidents, CSV, e-mail and assistant replies | `PiiProtectionTest`, `PiiMaskingTest`, `PiiMaskerTest`, `LogApiTest.listMasksPii`, `IncidentWorkflowTest.listFiltersAndMasking`, `ExportAuditAndAssistantTest.exportCsv`, `EmailDispatchTest`, `LogSearchApiTest.results_stayMasked` | [ ] |
| 3.2 | Unmask requires PII_DECRYPT and a 10–500 character justification; nothing is audited for rejected requests | `PiiProtectionTest.auditedUnmask`, `justificationRequired`, `unmaskRequiresPermission` | [ ] |
| 3.3 | Look-ups by customer identifier are written to the security audit log (`PII_LOOKUP`) | `LogSearchTest.customerLookupsAreFlaggedForAudit` (planner); **manual:** confirm the log line | [ ] |
| 3.4 | No PII in browser storage | `codebase.test.js` (only session/preferences modules use storage; preferences store theme and sidebar only) | [ ] |
| 3.5 | Application log lines mask phones and account numbers (messages and stack traces) | `logging/PiiMaskingConvertersTest`; **manual:** `grep -E '(\+?251[79][0-9]{8}|0[79][0-9]{8}|[0-9]{10,16})' /var/log/nib-monitor/*.log` on UAT returns only masked or non-customer values | [ ] |
| 3.6 | E-mail addresses and personal names are **not** masked in application logs | Known limitation — accept or raise a finding | [ ] |
| 3.7 | Leak sweep: with PII-bearing test data, every read endpoint, the CSV export and the assistant are searched for full account/phone numbers | `PiiLeakCrawlTest` (as administrator); **manual:** repeat on UAT data per role | [ ] |

## 4. Audit trail integrity

| # | Check | Automated evidence | Reviewer |
| :--- | :--- | :--- | :---: |
| 4.1 | PII audit is insert-only in the application (`@Immutable`, no update/delete repository methods) | `PiiProtectionTest.auditLedgerIsAppendOnly` | [ ] |
| 4.2 | MySQL triggers reject `UPDATE` and `DELETE` on `pii_audit_logs` | `MySqlCompatibilityTest.auditLedgerIsAppendOnly` (MySQL suite) | [ ] |
| 4.3 | Runtime account cannot change the audit ledger. Default: schema-level DML for `nib_app`, with UPDATE/DELETE blocked by the triggers (`nib_app` has no TRIGGER privilege to drop them). Optional hardening: `02-grant-runtime-privileges.sql` (SELECT, INSERT only on `pii_audit_logs`). Record which model is used. | `MySqlCompatibilityTest.auditLedgerIsAppendOnly`; **manual:** `SHOW GRANTS FOR nib_app`, attempt an UPDATE as `nib_app` on UAT | [ ] |
| 4.4 | Audit ledger readable only by PII_DECRYPT holders; justification masked in the view | `PiiProtectionTest.auditLedgerAccess`, `ExportAuditAndAssistantTest.auditLedgerFilters` | [ ] |
| 4.5 | Retention never purges the audit ledger, incidents or users | `RetentionAndCachingTest.purgeRespectsPolicy` | [ ] |
| 4.6 | Security-audit log written for logins, lockouts, unmask, export, uploads, admin and retention actions; kept 365 days; shipped to SIEM | **manual** | [ ] |

## 5. Input validation and injection

| # | Check | Automated evidence | Reviewer |
| :--- | :--- | :--- | :---: |
| 5.1 | SQL metacharacters in search are data; LIKE wildcards escaped; full-text operators stripped | `LogApiTest.searchWithSqlMetacharacters`, `HttpHardeningTest.likeWildcardsAreEscaped`, `LogSearchTest.operatorsAreStripped` | [ ] |
| 5.2 | Paging bounded (size ≤ 100), search ≤ 200 chars, sort fields whitelisted | `HttpHardeningTest.pageSizeIsCapped`, `overlongSearchIsRejected` | [ ] |
| 5.3 | CSV formula injection neutralised | `ExportAuditAndAssistantTest.exportEscapesFormulas` | [ ] |
| 5.4 | Upload: only .log/.txt, ≤ 50 MB, server-chosen spool file name, path traversal harmless, duplicates refused | `HttpHardeningTest.uploadRejectsOtherFileTypes`, `LogApiTest.Upload` (`pathTraversalFilename`, `duplicateUploadIsRejected`, `spoolIsCleanedUp`) | [ ] |
| 5.5 | Corrupt or hostile log content: control characters stripped, fields clipped, bad lines isolated | `LogApiTest.Upload.corruptLineDoesNotAbortBatch`, `IngestionPipelineTest.badLineIsIsolated` | [ ] |
| 5.6 | HTML in log data cannot execute in the UI or e-mail | `EmailDispatchTest` (HTML escaped); `codebase.test.js` (no raw HTML rendering) | [ ] |
| 5.7 | **Manual:** fuzz the API with the bank's DAST tool on the UAT system | — | [ ] |

## 6. Secrets and configuration

| # | Check | Automated evidence | Reviewer |
| :--- | :--- | :--- | :---: |
| 6.1 | No secrets or demo passwords in the frontend bundle or sources | `codebase.test.js` | [ ] |
| 6.2 | Production refuses development secrets, malformed keys, demo seeding, schema-mutating `ddl-auto`, Flyway clean | `ProductionSafetyValidatorTest`, `JwtTokenProviderTest` (weak key) | [ ] |
| 6.3 | Simulation disabled in production | `SimulationDisabledTest`; runbook smoke test 13 | [ ] |
| 6.4 | SMTP password stored AES-256-GCM-encrypted; tampering detected | `EncryptionServiceTest` | [ ] |
| 6.5 | Env file and backup key root-owned, mode 600; secrets unique to production and stored in the vault | **manual** (runbook §1.6, §2.7) | [ ] |
| 6.6 | Database accounts least-privilege: `nib_app` DML only (schema level, or table level after `02-*.sql`), no DDL or TRIGGER; `nib_migrator` DDL used only for migrations; `nib_backup`@localhost SELECT, SHOW VIEW, TRIGGER, EVENT; TLS required for remote accounts | **manual** `SHOW GRANTS` | [ ] |

## 7. HTTP, TLS and network

| # | Check | Automated evidence | Reviewer |
| :--- | :--- | :--- | :---: |
| 7.1 | Headers: CSP `default-src 'self'`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, HSTS, Permissions-Policy | `HttpHardeningTest.securityHeaders` | [ ] |
| 7.2 | Uniform JSON errors, no stack traces or internals | `HttpHardeningTest`, `AuthApiTest` (error shape) | [ ] |
| 7.3 | Only health/info exposed under `/actuator`; health details for administrators only; OpenAPI (`/docs`, `/v3/api-docs`) served only with the dev/uat profiles, outside `/api/**`, under the strict CSP, and refused at start-up in production | `OperationsEndpointsTest`, `ApiDocumentationTest`, `ProductionSafetyValidatorTest.apiDocumentationOnlyWithUatProfile`; runbook smoke tests 1, 2, 6 | [ ] |
| 7.4 | Application listens on 127.0.0.1 only; TLS 1.2+ at nginx with the bank certificate; HTTP redirected | **manual** (`ss -ltnp`, `testssl.sh` or the bank's TLS scanner) | [ ] |
| 7.5 | CORS disabled (same origin) in production | **manual:** `NIB_CORS_ALLOWED_ORIGINS` empty | [ ] |
| 7.6 | Client IP in the audit comes only from the trusted proxy (`NIB_FORWARD_HEADERS_STRATEGY=native`) | **manual** | [ ] |

## 8. Dependencies and build

| # | Check | Evidence | Reviewer |
| :--- | :--- | :--- | :---: |
| 8.1 | Backend dependency scan (e.g. OWASP Dependency-Check) — no unaccepted high/critical findings | **manual / bank tooling** | [ ] |
| 8.2 | Frontend `npm audit --omit=dev` — no unaccepted high/critical findings | **manual** | [ ] |
| 8.3 | Release JAR built from the tagged commit; SHA-256 recorded and verified on the server | Runbook §1.2, §1.6 | [ ] |
| 8.4 | Test and coverage reports attached (`mvn verify`: tests + ≥ 70 % service-layer coverage) | `backend/target/site/jacoco` | [ ] |

## 9. Availability and recovery

| # | Check | Evidence | Reviewer |
| :--- | :--- | :--- | :---: |
| 9.1 | Nightly encrypted backup runs; copies stored off-server; 14-day local retention | **manual** (OPERATIONS §4) | [ ] |
| 9.2 | Restore tested successfully (record date and duration) | **manual** (OPERATIONS §4.2) | [ ] |
| 9.3 | Ingestion is exactly-once across crashes and restarts | `IngestionPipelineTest.crashAndResumeIsExactlyOnce`, `ScheduledLogWatcherTest.resumesInterruptedJobExactlyOnce` | [ ] |
| 9.4 | Service restarts automatically; health monitored by the bank's monitoring system | **manual** | [ ] |

---

## 10. Findings and sign-off

| # | Finding | Severity | Owner | Resolution / risk acceptance | Closed |
| :--- | :--- | :--- | :--- | :--- | :---: |
| | | | | | [ ] |

| Role | Name | Date | Signature |
| :--- | :--- | :--- | :--- |
| Information security reviewer | | | |
| Application owner | | | |
| Internal audit (optional) | | | |
