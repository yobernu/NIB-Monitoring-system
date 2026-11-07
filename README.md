# Nib Bank - Log Monitoring and Transaction Correlation System

Enterprise-grade, full-stack Log Monitoring and Multi-Hop Transaction Correlation platform designed for **Nib Bank (S.C.)**.

---

## 🏛️ System Architecture & Technology Stack

- **Backend**: Java 21, Spring Boot 3.3.4, Spring Data JPA, Spring Security with Dynamic RBAC, JJWT, JavaMail
- **Database**: MySQL (Production profile `mysql`) / Embedded H2 with MySQL dialect compatibility (Zero-config development profile `dev`)
- **Encryption**: AES-256-GCM (Galois/Counter Mode) authenticated encryption for secrets at rest
- **Frontend**: React 18, React Router, Vite, Tailwind CSS (design tokens, light/dark themes), Recharts, Lucide Icons, Axios — Nib Brown `#6B3410` primary, Nib Gold `#F2A900` accent

---

## 🚀 Key Features

### 1. Heterogeneous Log Ingestion & Parsing Engine
- **Pipe-Delimited Parser**: Ingests Nib SuperApp API logs:
  `TIMESTAMP | LEVEL | SERVER | SERVICE | TX_ID | PHONE | ACCOUNT | AMOUNT | MESSAGE [| EXCEPTION]`
- **XML / Bracketed Parser**: Ingests WSO2 Enterprise Service Bus & EthSwitch IPS Gateway logs:
  `[TIMESTAMP] [LEVEL] [SERVER] [SERVICE] <TransactionId>...</TransactionId><SenderAccount>...</SenderAccount>...`
- **Standard Parser**: Ingests Temenos T24 Core Banking ledger postings and infrastructure logs.
- **Multipart Log File Upload**: `POST /api/logs/upload` allows operators to upload `.log` files directly to designated server nodes.
- **Scheduled Background Directory Watcher**: Automated `@Scheduled` watcher continuously scans `./data/logs/watch/` for new `.log` files, ingests them into the database, correlates transactions, and archives them to `processed/`.
- **Graceful Nullable Transaction Attributes**: Handles both financial customer transactions and infrastructure logs without account/phone numbers.

### 2. Multi-Hop Transaction Tracing & Latency Correlation
- Correlates transactions across distributed server hops:
  $$\text{SuperApp (Hop 1)} \longrightarrow \text{WSO2 ESB (Hop 2)} \longrightarrow \text{EthSwitch IPS / T24 Core (Hop 3/4)}$$
- Automatically computes per-hop execution latency (ms) and total end-to-end turnaround time.
- Identifies intermediate breakdown points (e.g. insufficient funds at T24 or network socket timeout at EthSwitch).

### 3. Server Management & Origin Attribution
- Dedicated **Servers Page** managing 4 core banking nodes:
  1. `nib-superapp-srv01` (Nib SuperApp API Gateway)
  2. `nib-wso2-esb01` (Nib WSO2 Enterprise Service Bus)
  3. `nib-t24-core01` (Nib Temenos T24 Core Banking)
  4. `nib-ethswitch-gw01` (Nib EthSwitch IPS Gateway)
- **Direct Upload Option**: Each server card features an intuitive "Upload Log File" button to parse and attribute files to that node with immediate UI refresh.
- Explicit server attribution badge on every log entry.
- Dynamic health states: `ONLINE`, `DEGRADED`, `OFFLINE`.

### 4. User Management & Dynamic RBAC
- Dedicated **Users Page** with staff directory, role badges, active/disabled status toggles, dynamic role modifier, and "Add Staff Account" modal.
- **Development personas** (`dev`/`test` profiles only, defined in `application-dev.yml`): `tiruwork` (ADMIN), `emeliya` (OPERATOR), `hilwa` (AUDITOR), `taye` (SUPPORT). They are never created in production, and any production account still using a previously published demo password is forced to change it at next login.
- **Dynamic Endpoints**:
  - `GET /api/users`: List all staff accounts with dynamic roles & permissions
  - `POST /api/users`: Create a new staff account with BCrypt password hashing
  - `PUT /api/users/{id}/status`: Toggle account active/disabled state
  - `PUT /api/users/{id}/roles`: Dynamically update/assign roles
  - `GET /api/roles`: List all system roles and permissions

### 6. Conversational AI Chatbot Assistant
- Embedded floating drawer widget allowing NOC operators to ask queries in plain English:
  - *"Trace TX-NIB-10001"* $\rightarrow$ Returns step-by-step multi-hop pipeline and hop latencies.
  - *"Show server status"* $\rightarrow$ Displays health and volume for the 4 core banking nodes.
  - *"Show recent errors"* $\rightarrow$ Highlights critical system errors and stack traces.
  - *"Give me dashboard stats"* $\rightarrow$ Aggregates real-time metrics.

### 7. Automated Alerting & Operations Gateway
- Severity-based incident management (`LOW`, `MEDIUM`, `HIGH`, `CRITICAL`).
- One-click incident acknowledgement and email dispatch to the bank's NOC operations gateway (`operations@nibbank.et`).

---

## 🏃 Running the Application

### Local development (dev profile)

`mvn spring-boot:run` activates the `dev` profile automatically: local MySQL (`root/root` unless overridden), public development secrets, demo personas, simulation enabled, CORS for the Vite dev server.

```bash
# Terminal 1: backend on :8080
cd backend && mvn spring-boot:run

# Terminal 2 (optional): frontend with hot reload on :5174 (proxies /api to :8080)
cd frontend && npm install && npm run dev
```

### Production / on-prem (packaged JAR)

The packaged JAR has **no default secrets**. It refuses to start when a secret is missing, malformed, or equal to a public development value, or when demo seeding is enabled.

```bash
cd frontend && npm ci && npm run build:embed   # builds the UI and embeds it into backend static resources
cd ../backend && mvn clean package          # runs the full test suite
java -jar target/nib-monitor-1.0.0.jar      # with the environment below (e.g. systemd EnvironmentFile, chmod 600)
```

| Variable | Required | Notes |
| :--- | :--- | :--- |
| `SPRING_PROFILES_ACTIVE` | recommended | `prod` |
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | yes | Dedicated least-privilege MySQL user (never `root`) |
| `NIB_JWT_SECRET` | yes | `openssl rand -base64 64` (≥ 384 bits, HS384) |
| `NIB_AES_MASTER_KEY` | yes | `openssl rand -hex 32` (256-bit AES-GCM key) |
| `NIB_BOOTSTRAP_ADMIN_USERNAME` / `_PASSWORD` / `_EMAIL` | first start only | Creates the first administrator when no account exists; password change is forced at first login. Remove afterwards. |
| `NIB_FORWARD_HEADERS_STRATEGY` | behind a proxy | `native` so audit logs record the real client IP from the bank's reverse proxy |
| `NIB_CORS_ALLOWED_ORIGINS` | no | Empty = same-origin only (default) |
| `NIB_LOG_WATCHER_DIRS` | no | Comma-separated incoming folders (default `./data/logs/watch/incoming`) |
| `NIB_SIMULATION_ENABLED` | no | Keep `false` in production |
| `NIB_ALERT_EMAIL_ENABLED` | no | `true` to e-mail alerts (otherwise the console reports *disabled* honestly) |
| `NIB_SMTP_HOST` / `NIB_SMTP_PORT` / `NIB_SMTP_USERNAME` / `NIB_SMTP_PASSWORD` | with e-mail | Bank SMTP relay (STARTTLS required by default); password also stored AES-256-GCM encrypted |
| `NIB_ALERT_EMAIL_TO` / `NIB_ALERT_EMAIL_FROM` | no | Default `operations@nibbank.et` / `alerts@nibbank.et` |
| `NIB_ALERT_EMAIL_AUTO_CRITICAL` | no | `true` = rule-raised CRITICAL alerts are e-mailed automatically |
| `NIB_ALERT_RULES_ENABLED` | no | Alert rules engine (burst > 5 errors/60 s, latency > 3500 ms, node DEGRADED/OFFLINE); default `true` |
| `NIB_ALERT_SILENCE_MINUTES` | no | Raise an alert when a node sends no logs for N minutes; `0` (default) disables |
| `NIB_EXPORT_MAX_ROWS` | no | CSV export cap (default 10,000 rows) |

**Node metrics agent.** `deploy/node-metrics-agent.sh` runs on each monitored Linux node (cron, every minute) and pushes CPU / memory / disk utilisation to the console. Give each node its own service account holding `SERVERS_MANAGE`; configuration lives in `/etc/nib-monitor/agent.env` (root-only).

Security behaviour in brief: every `/api/**` call needs a JWT and the matching permission; failed logins are rate-limited (5 per account / 15 min); passwords need 12+ characters with upper, lower, digit and symbol; customer PII is masked in every API response and only revealed through the audited unmask workflow (justification required, append-only `pii_audit_logs`, protected by MySQL triggers — see `src/main/resources/db/mysql/pii-audit-immutability.sql`).

---

## 🧪 Running Automated Tests

```bash
cd backend && mvn clean test     # in-memory H2 (MySQL mode); never touches the real database
cd frontend && npm test && npm run lint
```
Covers parsers, ingestion, correlation, RBAC for every role, JWT/session revocation, lockout, password policy, PII masking and audited unmasking, error handling, security headers, and the UI permission gating.
