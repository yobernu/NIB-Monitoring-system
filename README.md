# Nib Bank - Log Monitoring and Transaction Correlation System

Enterprise-grade, full-stack Log Monitoring and Multi-Hop Transaction Correlation platform designed for **Nib Bank (S.C.)**.

---

## 🏛️ System Architecture & Technology Stack

- **Backend**: Java 21, Spring Boot 3.3.4, Spring Data JPA, Spring Security with Dynamic RBAC, JJWT, JavaMail
- **Database**: MySQL (Production profile `mysql`) / Embedded H2 with MySQL dialect compatibility (Zero-config development profile `dev`)
- **Encryption**: AES-256-GCM (Galois/Counter Mode) authenticated encryption for secrets at rest
- **Frontend**: React 18, Vite, Tailwind CSS, Lucide Icons, Axios (Nib Navy `#002B49` & Gold `#C59B27` branding)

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
- **Pre-Seeded Staff Personas**:
  - **Tiruwork** (`tiruwork` / `NibAdmin2026!`): `ROLE_ADMIN`
  - **Emeliya Abraham** (`emeliya` / `NibOperator2026!`): `ROLE_OPERATOR`
  - **Hilwa Bahru** (`hilwa` / `NibAuditor2026!`): `ROLE_AUDITOR`
  - **Taye** (`taye` / `NibSupport2026!`): `ROLE_SUPPORT`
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

### Option A: Complete All-in-One Standalone Application (Backend + Frontend)

The compiled frontend is embedded inside Spring Boot's static resources.

```powershell
# Set Java 21 environment and run
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12.1"
cd backend
mvn spring-boot:run
```
Open **[http://localhost:8080](http://localhost:8080)** in your browser.

### Option B: Frontend Hot-Reloading Development Mode

For rapid frontend development with Vite HMR:

```powershell
# Terminal 1: Backend
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12.1"
cd backend
mvn spring-boot:run

# Terminal 2: Frontend
cd frontend
npm run dev
```
Open **[http://localhost:5173](http://localhost:5173)** in your browser (all `/api` calls are proxied to port 8080).

---

## 🧪 Running Automated Tests

Run the full end-to-end integration test suite:

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12.1"
cd backend
mvn clean test
```
Verifies table creation, heterogeneous parsing, multi-hop correlation, AES-256-GCM encryption, PII auditing, and chatbot queries.
