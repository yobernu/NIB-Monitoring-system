# NiB INTERNATIONAL BANK
## Enterprise Log Monitoring System
### Operations Manual & User Guide

**System Name:** NiB Monitor  
**System Description:** Enterprise Log Monitoring & Multi-Hop Transaction Correlation System  
**Version:** 2.6.0-PROD  
**Target Environment:** Java 21 LTS | Spring Boot 3.3.4 | MySQL 8.0 | React 18  

---

## Document Control

| Item | Details |
| :--- | :--- |
| **Document Title** | NiB Monitor Operations Manual & User Guide |
| **System** | NiB International Bank Enterprise Log Monitoring System |
| **Version** | 2.6.0-PROD |
| **Primary Users** | NOC Engineers, Tier-2/3 Support Specialists, Compliance Officers, System Administrators |
| **Backend Runtime** | Java 21 LTS / Spring Boot 3.3.4 |
| **Database** | MySQL Server 8.0 (Database: `niB_mOnitor`) |
| **Frontend Framework** | React 18 / Vite 5 / Tailwind CSS (Luxury Espresso & Gold Theme) |
| **Document Purpose** | Comprehensive system operation, monitoring, troubleshooting, and administration guide synchronized with the live codebase |

---

## Table of Contents
1. [Introduction](#1-introduction)
   - [1.1 Purpose of This Guide](#11-purpose-of-this-guide)
2. [System Overview](#2-system-overview)
   - [2.1 What Is NiB Monitor?](#21-what-is-nib-monitor)
   - [2.2 Main Capabilities](#22-main-capabilities)
3. [System Architecture](#3-system-architecture)
   - [3.1 Technology Stack](#31-technology-stack)
   - [3.2 Banking System Topology](#32-banking-system-topology)
4. [Log Processing and Data Flow](#4-log-processing-and-data-flow)
   - [4.1 Ingestion Pipeline](#41-ingestion-pipeline)
   - [4.2 Ingestion Methods](#42-ingestion-methods)
5. [Installation and Initial Setup](#5-installation-and-initial-setup)
   - [5.1 System Requirements](#51-system-requirements)
   - [5.2 Environment Verification](#52-environment-verification)
6. [Database Setup](#6-database-setup)
   - [6.1 Create the Database](#61-create-the-database)
   - [6.2 Schema & Sequence Management](#62-schema--sequence-management)
7. [Starting the System](#7-starting-the-system)
   - [7.1 Start the Backend Service](#71-start-the-backend-service)
   - [7.2 Start the Frontend Development Server](#72-start-the-frontend-development-server)
   - [7.3 Single-Bundle Production Deployment](#73-single-bundle-production-deployment)
8. [User Authentication](#8-user-authentication)
   - [8.1 Available User Roles & Permissions](#81-available-user-roles--permissions)
   - [8.2 Initial Staff Credentials](#82-initial-staff-credentials)
9. [Using the Monitoring Dashboard](#9-using-the-monitoring-dashboard)
   - [9.1 Visual Theme & Layout](#91-visual-theme--layout)
   - [9.2 Navigation Structure](#92-navigation-structure)
   - [9.3 Real-Time Telemetry Tickers](#93-real-time-telemetry-tickers)
10. [Business Transaction Monitoring](#10-business-transaction-monitoring)
    - [10.1 Business Transactions Only Filter](#101-business-transactions-only-filter)
    - [10.2 Noise Suppression Rationale](#102-noise-suppression-rationale)
11. [Transaction Monitoring and Correlation](#11-transaction-monitoring-and-correlation)
    - [11.1 Multi-Hop Transaction Tracking](#111-multi-hop-transaction-tracking)
    - [11.2 Transaction Trace & Ledger](#112-transaction-trace--ledger)
12. [Live Transaction Simulation](#12-live-transaction-simulation)
    - [12.1 Purpose & Execution](#121-purpose--execution)
    - [12.2 Multi-Hop Sequence](#122-multi-hop-sequence)
13. [Customer Information and PII Protection](#13-customer-information-and-pii-protection)
    - [13.1 Data Masking Conventions](#131-data-masking-conventions)
    - [13.2 Audited PII Unmasking Workflow](#132-audited-pii-unmasking-workflow)
    - [13.3 Regulatory Audit Trail](#133-regulatory-audit-trail)
14. [Alerts and Incident Management](#14-alerts-and-incident-management)
    - [14.1 Viewing & Filtering Alerts](#141-viewing--filtering-alerts)
    - [14.2 Acknowledging Alerts](#142-acknowledging-alerts)
    - [14.3 Escalating & Creating Incidents](#143-escalating--creating-incidents)
15. [Server and Infrastructure Monitoring](#15-server-and-infrastructure-monitoring)
    - [15.1 Monitored Core Banking Nodes](#151-monitored-core-banking-nodes)
    - [15.2 Node Telemetry & Status Override](#152-node-telemetry--status-override)
16. [Log File Upload](#16-log-file-upload)
    - [16.1 Direct Web Ingestion](#161-direct-web-ingestion)
    - [16.2 Large Log Files & Directory Watcher](#162-large-log-files--directory-watcher)
17. [Operational Tools: AI Assistant & CSV Export](#17-operational-tools-ai-assistant--csv-export)
    - [17.1 AI Chatbot Assistant](#171-ai-chatbot-assistant)
    - [17.2 Telemetry CSV Export](#172-telemetry-csv-export)
18. [REST API Reference](#18-rest-api-reference)
19. [Security Guidelines](#19-security-guidelines)
20. [Troubleshooting](#20-troubleshooting)
21. [Operational Workflow](#21-operational-workflow)
22. [Daily Operator Checklist](#22-daily-operator-checklist)
23. [System Maintenance](#23-system-maintenance)
24. [Important Operational Notes](#24-important-operational-notes)
25. [Quick Reference](#25-quick-reference)
26. [Conclusion](#26-conclusion)

---

## 1. Introduction

### 1.1 Purpose of This Guide
This guide provides operational, administrative, and technical instructions for the **NiB International Bank Enterprise Log Monitoring System (NiB Monitor)**. 

It is designed to instruct authorized bank personnel on how to:
- Start, configure, and maintain the production monitoring platform.
- Monitor real-time banking transactions and heterogeneous system logs.
- Trace distributed transactions across multi-hop banking infrastructure.
- Identify, investigate, acknowledge, and escalate operational alerts.
- Filter high-frequency infrastructure noise to isolate customer payment issues.
- Conduct audited unmasking of sensitive Customer Personally Identifiable Information (PII).
- Upload and ingest bulk log files through web APIs or directory watchers.
- Monitor the health, CPU, memory, and status of connected banking nodes.
- Leverage the conversational AI Chatbot for rapid incident triage.
- Export filtered telemetry datasets for audit and reconciliation.
- Diagnose and troubleshoot system anomalies efficiently.

### 1.2 Target Audience
- **Network Operations Center (NOC) Engineers**: Real-time surveillance, system uptime verification, alert triage.
- **Tier-2 & Tier-3 Support Specialists**: Root-cause analysis of payment drop-offs, latency bottleneck tracing.
- **Compliance & Risk Auditors**: Oversight of customer PII access, inspection of immutable audit ledgers.
- **System Administrators & DBAs**: Server maintenance, log ingestion directory management, database tuning.

---

## 2. System Overview

### 2.1 What Is NiB Monitor?
NiB Monitor is an enterprise log monitoring and transaction correlation platform specifically engineered for **Nib International Bank (S.C.)**. It provides unified visibility into banking activity across multiple distributed server nodes.

The system aggregates disparate log formats from mobile gateways, enterprise integration middleware, national switches, and core banking ledgers, normalizes them into structured events, stores them in MySQL, and presents them in an ultra-responsive, luxury fintech dashboard.

### 2.2 Main Capabilities

```
+--------------------------------------------------------------------------------------------------+
|                                NiB Monitor Core Capabilities                                     |
+-----------------------------------+--------------------------------------------------------------+
| 1. Centralized Log Monitoring     | Multi-format ingestion (Pipe, XML, Standard) into MySQL      |
| 2. Multi-Hop Transaction Tracking | End-to-end tracing across 4 banking nodes with hop latency   |
| 3. Noise Suppression Filtering    | Eliminates ORM statements, keep-alives, and background noise |
| 4. Security & PII Protection      | Default data masking with AES-256-GCM and audited unmasking  |
| 5. Alert & Incident Management    | Real-time alerts, operator ownership, email dispatch         |
| 6. Infrastructure Telemetry       | Real-time node status, CPU, memory, and storage metrics      |
| 7. AI Chatbot Assistant           | Conversational operational assistant for telemetry triage   |
| 8. Telemetry CSV Export           | RFC-4180 compliant CSV export with UTF-8 BOM encoding        |
+-----------------------------------+--------------------------------------------------------------+
```

---

## 3. System Architecture

### 3.1 Technology Stack

| Component | Technology / Framework | Details |
| :--- | :--- | :--- |
| **Backend Runtime** | Java 21 LTS | 64-bit JVM, Pattern Matching, Virtual Threads |
| **Backend Framework** | Spring Boot 3.3.4 | Spring Web, Spring Data JPA, Spring Security 6 |
| **Relational Database** | MySQL Server 8.0+ | Database: `niB_mOnitor` (InnoDB, UTF-8 MB4) |
| **Connection Pool** | HikariCP 5.1.0 | High-performance pooled database connections |
| **Frontend Framework** | React 18 | Vite 5.4 build system, Component-based architecture |
| **UI Styling** | Tailwind CSS 3.4 | Luxury Glassmorphism: `#0D0A09` espresso, `#D4AF37` gold |
| **Iconography** | Lucide React | Lightweight vector symbols |
| **Encryption at Rest** | AES-256-GCM | Authenticated Galois/Counter Mode for system secrets |
| **Authentication** | JWT (HMAC-SHA384) | Stateless bearer token authentication |

### 3.2 Banking System Topology

NiB Monitor surveils a distributed 4-node enterprise banking topology representing the mission-critical payment path:

```
[Customer / Mobile SuperApp]
            |
            v
+-----------------------+     +-----------------------+
|  nib-superapp-srv01   | --> |    nib-wso2-esb01     |
| (SuperApp API Gateway)|     | (Enterprise Service   |
| IP: 10.10.10.21       |     |  Bus Middleware)      |
| Format: Pipe-Delimited|     | IP: 10.10.20.15       |
+-----------------------+     | Format: Bracketed XML |
                              +-----------------------+
                                          |
                        +-----------------+-----------------+
                        |                                   |
                        v                                   v
             +-----------------------+           +-----------------------+
             |  nib-ethswitch-gw01   |           |    nib-t24-core01     |
             | (EthSwitch National   |           | (Temenos T24 Core     |
             |  IPS Gateway)         |           |  Banking Ledger)      |
             | IP: 10.10.40.12       |           | IP: 10.10.30.50       |
             | Format: Bracketed XML |           | Format: Standard Text |
             +-----------------------+           +-----------------------+
```

1. **Node 1 — SuperApp Gateway (`nib-superapp-srv01`)**:
   - Handles customer authentication, mobile application traffic, internet banking API calls.
   - Initial entry point for transfers, balance inquiries, and utility bill payments.
2. **Node 2 — WSO2 Enterprise Service Bus (`nib-wso2-esb01`)**:
   - Manages service orchestration, protocol transformation, message validation, and security routing.
3. **Node 3 — EthSwitch Gateway (`nib-ethswitch-gw01`)**:
   - Connects Nib Bank to the Ethiopian National Payment Switch (EthSwitch) for instant interbank transfers.
4. **Node 4 — T24 Core Banking System (`nib-t24-core01`)**:
   - Authoritative Temenos T24 accounting system executing account debits, credits, ledger balances, and postings.

---

## 4. Log Processing and Data Flow

### 4.1 Ingestion Pipeline
Log entries transition through a standardized normalization workflow:

```mermaid
flowchart LR
    A["Log Source"] --> B["Log Ingestion Engine"]
    B --> C["Strategy Parser"]
    C --> D["Normalization & Masking"]
    D --> E["MySQL Database"]
    E --> F["Transaction Correlation"]
    F --> G["Web Operations Dashboard"]
```

### 4.2 Ingestion Methods

#### Method 1 — Automatic Directory Monitoring
Log files placed in the watched directory are automatically processed:
```
./data/logs/watch/incoming/
```
The scheduled watcher scans every 3000 ms, identifies the origin server from the file name, ingests lines, correlates multi-hop transactions, and safely archives the file to `./data/logs/watch/incoming/processed/` with a timestamp prefix.

#### Method 2 — REST API Upload
Authorized operators can upload `.log` files directly via HTTP:
```http
POST /api/logs/upload
Content-Type: multipart/form-data
```
Parameters:
- `file`: Multipart binary file ($\le 50$ MB).
- `serverName`: Target banking node (e.g. `nib-superapp-srv01`).

---

## 5. Installation and Initial Setup

### 5.1 System Requirements
Before starting NiB Monitor, verify that the host machine satisfies:
- **Operating System:** Windows Server 2019/2022, Windows 10/11, Ubuntu 22.04 LTS, or RHEL 8+.
- **Java Development Kit (JDK):** JDK 21 LTS (64-bit).
- **Relational Database:** MySQL Server 8.0+.
- **Node.js Environment:** Node.js v18+ and npm v9+ (for frontend development builds).
- **Available RAM:** Minimum 4 GB (8 GB recommended for bulk ingestion).
- **Disk Storage:** Minimum 20 GB dedicated storage for logs and indices.

### 5.2 Environment Verification
Open PowerShell and verify prerequisites:
```powershell
# Verify Java version (must be 21)
java -version

# Verify Node.js and npm
node -v
npm -v

# Verify MySQL service status
Get-Service -Name MySQL*
```

---

## 6. Database Setup

### 6.1 Create the Database
Log into the MySQL server using an administrative account:
```sql
CREATE DATABASE IF NOT EXISTS niB_mOnitor 
  CHARACTER SET utf8mb4 
  COLLATE utf8mb4_unicode_ci;

-- Confirm creation
SHOW DATABASES LIKE 'niB_mOnitor';
```

### 6.2 Schema & Sequence Management
Spring Data JPA and Hibernate automatically generate and update table structures (`hibernate.ddl-auto: update`).
On application startup, `DataInitializer`:
- Resynchronizes table auto-increment primary key sequences to prevent collisions.
- Seeds default permissions, dynamic RBAC roles, staff accounts, server definitions, and AES-encrypted configs.

---

## 7. Starting the System

### 7.1 Start the Backend Service
From the repository root or `backend` folder:
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12.1"
$env:Path = "C:\Program Files\Java\jdk-21.0.12.1\bin;" + $env:Path

cd backend
java -Xms512m -Xmx2048m -jar target/nib-monitor-1.0.0.jar
```
The backend initializes and binds to port **8080**.

### 7.2 Start the Frontend Development Server
For active frontend development:
```powershell
cd frontend
npm install
npm run dev
```
The Vite development server binds to `http://localhost:5173`.

### 7.3 Single-Bundle Production Deployment
In production, the frontend is compiled and packaged directly into the Spring Boot JAR:
```powershell
# 1. Compile frontend
cd frontend
npm run build

# 2. Sync to Spring Boot static resources
Copy-Item -Path "dist/*" -Destination "../backend/src/main/resources/static/" -Recurse -Force

# 3. Package backend JAR
cd ../backend
mvn package -DskipTests

# 4. Run unified service
java -jar target/nib-monitor-1.0.0.jar
```
Access the complete dashboard directly at: **`http://localhost:8080/`**.

---

## 8. User Authentication

### 8.1 Available User Roles & Permissions
NiB Monitor features a Dynamic Role-Based Access Control (RBAC) model:

| Role Name | Description | Permissions Assigned |
| :--- | :--- | :--- |
| **`ROLE_ADMIN`** | Full Administrator | `LOGS_VIEW`, `LOGS_EXPORT`, `SERVERS_MANAGE`, `PII_DECRYPT`, `ALERTS_MANAGE`, `CHAT_ACCESS` |
| **`ROLE_OPERATOR`** | NOC Operations Engineer | `LOGS_VIEW`, `LOGS_EXPORT`, `SERVERS_MANAGE`, `ALERTS_MANAGE`, `CHAT_ACCESS` |
| **`ROLE_AUDITOR`** | Risk & Compliance Auditor | `LOGS_VIEW`, `PII_DECRYPT` |
| **`ROLE_SUPPORT`** | Tier-1 Support Specialist | `LOGS_VIEW`, `CHAT_ACCESS` |

### 8.2 Initial Staff Credentials

| Username | Password | Full Name | Department / Persona | Role |
| :--- | :--- | :--- | :--- | :--- |
| **`tiruwork`** | `NibAdmin2026!` | Tiruwork | Executive Security & IT | `ROLE_ADMIN` |
| **`emeliya`** | `NibOperator2026!` | Emeliya Abraham | NOC & Integration Operations | `ROLE_OPERATOR` |
| **`hilwa`** | `NibAuditor2026!` | Hilwa Bahru | Risk & Compliance Audit | `ROLE_AUDITOR` |
| **`taye`** | `NibSupport2026!` | Taye | Customer Support & Incident Desk | `ROLE_SUPPORT` |
| **`admin`** | `NibAdmin2026!` | Nib Administrator | Enterprise Security Root | `ROLE_ADMIN` |

---

## 9. Using the Monitoring Dashboard

### 9.1 Visual Theme & Layout
The interface is designed with a **luxury fintech glassmorphism aesthetic**:
- **Background:** Deep cinematic espresso brown (`#0D0A09`) with a subtle geometric honeycomb pattern.
- **Accents:** Warm radiant gold-to-amber metallic gradients (`#D4AF37`, `#FDE047`).
- **Cards & Modals:** Frosted glass panels (`bg-[#1A1210]/70 backdrop-blur-xl border border-[#D4AF37]/25`).
- **Header:** Features the official Nib Bank emblem, title, NOC Monitor badge, navigation tabs, and pinned controls.

### 9.2 Navigation Structure
- **Dashboard:** High-level operational overview, volume counts, and health status.
- **Transactions:** Multi-hop transaction ledger, latency charts, and hop breakdowns.
- **Servers:** Node status cards for all 4 servers, direct log upload modal.
- **Logs:** Paginated log grid, search, filters, modal inspector, and CSV export.
- **Users:** Staff management, role assignment, account activation toggles.
- **Alerts:** Paginated operational alerts, acknowledgment controls, incident creation.

### 9.3 Real-Time Telemetry Tickers
- **SystemHealthTicker:** Shows overall banking infrastructure status, online server count (e.g. 4/4), and active warning counts.
- **MetricsTicker:** Live telemetry marquee displaying total logs, error rates, average latency, and active alerts.

---

## 10. Business Transaction Monitoring

### 10.1 Business Transactions Only Filter
The **"Business Transactions Only"** toggle switch in the Log Viewer isolates real financial transactions from system noise.

```
[Mode: All Modes v]   [X] Business Transactions Only (Active)   [Server: All Servers v]
```

When enabled:
- The backend evaluates `transactionId IS NOT NULL AND transactionId != '' AND transactionId != 'N/A'`.
- Only records containing customer financial actions (transfers, debits, credits) are shown.

### 10.2 Noise Suppression Rationale
Enterprise banking nodes generate millions of framework-level lines. For example:
- Database ORM statements and SQL loop markers (`END;`).
- Connection pool keep-alive pings.
- Internal thread pool check-ins.
- .NET runtime stack traces (`at System.Net.Http...`, `at Microsoft...`).

The ingestion pipeline automatically suppresses infrastructure noise, ensuring the operations team focuses exclusively on genuine banking events.

---

## 11. Transaction Monitoring and Correlation

### 11.1 Multi-Hop Transaction Tracking
A single customer transfer traverses multiple systems before final ledger posting:

$$\text{Customer Mobile App} \xrightarrow{\text{Hop 1}} \text{SuperApp} \xrightarrow{\text{Hop 2}} \text{WSO2 ESB} \xrightarrow{\text{Hop 3}} \text{EthSwitch / T24 Core}$$

NiB Monitor correlates these distinct log entries using a unique `transactionId` (e.g., `TX-LIVE-8693`).

### 11.2 Transaction Trace & Ledger
Selecting a transaction in the **Transactions** view displays:
- Overall transaction status (`SUCCESS`, `PENDING`, `FAILED`).
- Source and destination accounts (7000-series).
- Step-by-step sequence diagram of server hops.
- Per-hop latency calculation (in milliseconds) and total end-to-end turnaround time.
- Associated raw log entries for each hop.

---

## 12. Live Transaction Simulation

### 12.1 Purpose & Execution
Operators can verify correlation and system responsiveness without waiting for live customer traffic:
- Click the **"Simulate Live"** button in the top navigation bar.
- Or send an HTTP POST request:
  ```http
  POST /api/logs/simulate
  ```

### 12.2 Multi-Hop Sequence
The simulator immediately generates 3 synchronized log records:
1. `nib-superapp-srv01`: Customer initiates fund transfer.
2. `nib-wso2-esb01`: ESB validates account and transforms XML message.
3. `nib-t24-core01`: Core ledger posts debit/credit and confirms success.

Switching the Log Viewer mode to `🔴 Online (Live Active)` displays these new records in real time.

---

## 13. Customer Information and PII Protection

### 13.1 Data Masking Conventions
In compliance with National Bank of Ethiopia regulatory guidelines, Personally Identifiable Information (PII) is masked by default:
- **Phone Numbers:** `+2519****0207`
- **Account Numbers:** `7000****0207`

### 13.2 Audited PII Unmasking Workflow
When an authorized investigator (holding `PII_DECRYPT`) needs plaintext data:
1. In the log table or detail modal, click the **Eye / Unmask** button.
2. Enter a mandatory, non-empty **Business Justification** (e.g., *"Customer disputed transaction ref #99218"*).
3. Click **"Authorize & Unmask"**.
4. The system reveals the decrypted plaintext account and phone number for that record only.

### 13.3 Regulatory Audit Trail
Every unmasking event writes an immutable entry into the `pii_audit_logs` database table:
- Operator username.
- Target log entry ID.
- Exact justification provided.
- Client IP address.
- UTC timestamp down to the millisecond.

The audit log cannot be edited or deleted through the application interface.

---

## 14. Alerts and Incident Management

### 14.1 Viewing & Filtering Alerts
The **Alerts** view provides paginated access to operational warnings and failures:
- **Severity Levels:** `CRITICAL`, `ERROR`, `WARNING`, `INFO`.
- **Filtering:** Filter by acknowledgment state, severity, or free-text search.
- **Badge Counter:** Red glowing badge in the top navigation bar reflects the count of unacknowledged alerts.

### 14.2 Acknowledging Alerts
- Click **"Acknowledge"** on any active alert.
- The alert records the operator's username and timestamp, suppressing duplicate escalations.

### 14.3 Escalating & Creating Incidents
- Click **"Convert to Incident"** to create a tracked ticket with priority, assigned engineer, and notes.
- Click **"Dispatch Email"** to trigger an automated notification to `operations@nibbank.et`.

---

## 15. Server and Infrastructure Monitoring

### 15.1 Monitored Core Banking Nodes

| Node Name | Display Name | IP Address | Log Format | Critical Role |
| :--- | :--- | :--- | :--- | :--- |
| `nib-superapp-srv01` | Nib SuperApp API Gateway | 10.10.10.21 | Pipe-Delimited | Mobile / Internet banking ingress |
| `nib-wso2-esb01` | Nib WSO2 Enterprise Bus | 10.10.20.15 | Bracketed XML | ESB routing and mediation |
| `nib-ethswitch-gw01` | Nib EthSwitch IPS Gateway | 10.10.40.12 | Bracketed XML | National instant payment switch |
| `nib-t24-core01` | Nib Temenos T24 Core | 10.10.30.50 | Standard Text | Central ledger balance operations |

### 15.2 Node Telemetry & Status Override
- View real-time status (`ONLINE`, `DEGRADED`, `OFFLINE`).
- Inspect CPU utilization, memory consumption, and indexed log volume.
- Authorized administrators can manually update node status for maintenance drills.

---

## 16. Log File Upload

### 16.1 Direct Web Ingestion
In the **Servers** page, each node card features an **"Upload Log File"** button:
1. Select the target server node.
2. Select a `.log` or `.txt` file ($\le 50$ MB).
3. Click **"Upload & Process"**.
4. The backend streams, parses, normalizes, and indexes records into MySQL immediately.

### 16.2 Large Log Files & Directory Watcher
For log files exceeding 50 MB (such as high-volume end-of-day T24 dumps):
1. Copy the file directly into:
   ```
   backend/data/logs/watch/incoming/
   ```
2. The background `ScheduledLogWatcher` detects the file, identifies the server from the filename, streams lines without memory bloat, and moves the file to `processed/`.

---

## 17. Operational Tools: AI Assistant & CSV Export

### 17.1 AI Chatbot Assistant
Accessible via the **"Chatbot"** button in the top navigation bar:
- **Endpoint:** `POST /api/chat`
- **Capabilities:**
  - Queries active system metrics, error counts, and alert statuses in natural language.
  - Explains log message error codes (e.g. ISO 8583 response codes).
  - Guides operators through troubleshooting workflows and unmasking rules.

### 17.2 Telemetry CSV Export
Located adjacent to the search bar in the **Logs** view:
- **Button:** Sleek gold-accented **"Export CSV"** button.
- **Behavior:** Fetches currently filtered log records and generates a RFC 4180-compliant `.csv` file.
- **Filename:** `nib_monitor_logs.csv`
- **Encoding:** Preprends UTF-8 Byte Order Mark (`\uFEFF`) ensuring Microsoft Excel renders formatting, timestamps, and customer accounts accurately.

---

## 18. REST API Reference

All protected endpoints require HTTP header: `Authorization: Bearer <JWT_TOKEN>`.

| Method | Endpoint Path | Query / Body Parameters | Description |
| :--- | :--- | :--- | :--- |
| `POST` | `/api/auth/login` | Body: `{"username": "...", "password": "..."}` | Authenticates user; returns JWT token. |
| `GET` | `/api/auth/me` | None | Returns profile of currently authenticated user. |
| `GET` | `/api/logs` | `page`, `size`, `serverName`, `logLevel`, `isOnline`, `businessOnly`, `search` | Returns paginated, filtered log records. |
| `GET` | `/api/logs/{id}` | Path: `id` | Retrieves full details of a single log entry. |
| `POST` | `/api/logs/{id}/unmask` | Body: `{"justification": "..."}` | Audited unmasking of PII (account/phone). |
| `POST` | `/api/logs/upload` | Multipart: `file`, `serverName` | Uploads and indexes a raw log file. |
| `POST` | `/api/logs/simulate` | None | Injects a simulated 3-hop customer payment. |
| `GET` | `/api/logs/stats` | None | Telemetry aggregates (total, online, alerts, errors). |
| `GET` | `/api/transactions` | `page`, `size`, `status`, `search` | Paginated transaction ledger records. |
| `GET` | `/api/transactions/{txId}` | Path: `txId` | Returns multi-hop trace, status, and hop latencies. |
| `GET` | `/api/transactions/{txId}/logs`| Path: `txId` | Returns all raw log entries linked to transaction. |
| `GET` | `/api/transactions/stats` | None | Aggregate volume and latency metrics. |
| `GET` | `/api/servers` | None | Returns health and log volume for all 4 nodes. |
| `GET` | `/api/servers/{name}` | Path: `name` | Details and telemetry for a specific node. |
| `POST` | `/api/servers/{name}/status` | Body: `{"status": "ONLINE"}` | Updates operational status of a node. |
| `GET` | `/api/alerts` | `page`, `size`, `severity`, `acknowledged`, `search` | Paginated operational and security alerts. |
| `GET` | `/api/alerts/active` | None | Returns list of unacknowledged active alerts. |
| `POST` | `/api/alerts/{id}/acknowledge`| Path: `id` | Marks alert as acknowledged by user. |
| `POST` | `/api/alerts/{id}/dispatch-email`| Path: `id` | Dispatches incident email alert to NOC. |
| `GET` | `/api/incidents` | `page`, `size`, `status` | Paginated list of tracked incidents. |
| `POST` | `/api/incidents` | Body: `{"title": "...", "severity": "..."}` | Creates a new tracked incident ticket. |
| `POST` | `/api/chat` | Body: `{"query": "..."}` | Submits query to conversational AI Chatbot. |
| `GET` | `/api/users` | None | Lists all staff accounts and assigned roles. |
| `POST` | `/api/users` | Body: `{"username": "...", "email": "...", "roles": [...]}` | Provisions a new staff account. |
| `PUT` | `/api/users/{id}/status` | Body: `{"enabled": true/false}` | Activates or deactivates a user account. |
| `GET` | `/api/roles` | None | Lists all configured roles and assigned permissions. |
| `GET` | `/api/audit/pii` | `page`, `size` | Paginated audit ledger of PII unmasking events. |

---

## 19. Security Guidelines

### 19.1 Recommended User Practices
- Keep your login credentials strictly confidential.
- Request PII unmasking only when required for legitimate customer dispute investigation.
- Provide clear, descriptive justification notes for compliance audit tracking.
- Acknowledge alerts promptly during your operational shift.
- Always log out of the workstation when stepping away.

### 19.2 Prohibited Actions
- Never share administrative credentials (`admin` / `tiruwork`) across staff members.
- Never attempt unauthorized access to unmasked customer accounts.
- Do not upload non-banking or malicious executable files through the log upload interface.
- Do not attempt to truncate or delete audit logs in `pii_audit_logs`.

---

## 20. Troubleshooting

### 20.1 Backend Cannot Connect to MySQL
- **Symptom:** `Communications link failure` on startup.
- **Resolution:**
  1. Verify MySQL 8.0 is running: `Get-Service -Name MySQL*`.
  2. Confirm database exists: `SHOW DATABASES LIKE 'niB_mOnitor';`.
  3. Verify connection settings in `backend/src/main/resources/application.yml`.

### 20.2 Port 8080 Is Already in Use
- **Symptom:** `Web server failed to start. Port 8080 was already in use.`
- **Resolution:**
  ```powershell
  $conn = Get-NetTCPConnection -LocalPort 8080 -ErrorAction SilentlyContinue
  if ($conn) { Stop-Process -Id $conn.OwningProcess -Force }
  ```

### 20.3 Windows Maven File Locking on Packaging
- **Symptom:** `Unable to rename ... nib-monitor-1.0.0.jar`.
- **Cause:** Running Java process locks the JAR file on Windows.
- **Resolution:** Terminate the running background service before running `mvn package -DskipTests`.

### 20.4 Large Log Upload Times Out
- **Symptom:** HTTP 413 or timeout during browser upload.
- **Resolution:** For files over 50 MB, drop the file directly into `backend/data/logs/watch/incoming/`. The background watcher processes it without HTTP buffer limits.

---

## 21. Operational Workflow

```
[Start Shift]
      |
      v
[1. Authenticate at http://localhost:8080/]
      |
      v
[2. Verify 4 Server Nodes in Servers View]
      |
      v
[3. Check Active Alerts Counter in Navbar]
      |
      v
[4. Enable 'Business Transactions Only' in Logs View]
      |
      v
[5. Inspect Failed or Delayed Transactions in Transactions View]
      |
      v
[6. Unmask Customer PII Only if Justified by Dispute Ticket]
      |
      v
[7. Acknowledge Alerts & Escalate to Incident if Necessary]
      |
      v
[End Shift / Handover]
```

---

## 22. Daily Operator Checklist

### 22.1 Start of Shift
- [ ] Confirm `http://localhost:8080/` is accessible.
- [ ] Log in using your assigned staff credentials.
- [ ] Verify that all 4 server nodes are in `ONLINE` status.
- [ ] Review any unacknowledged alerts from the previous shift.
- [ ] Confirm log ingestion counts are incrementing.

### 22.2 During Monitoring
- [ ] Keep **"Business Transactions Only"** enabled for routine surveillance.
- [ ] Monitor average multi-hop transaction latency.
- [ ] Investigate any transactions in `FAILED` status.
- [ ] Maintain PII data masking unless an authorized audit unmasking is required.
- [ ] Acknowledge critical alerts within the required SLA timeframe.

### 22.3 End of Shift
- [ ] Confirm all critical alerts have been acknowledged or assigned.
- [ ] Document outstanding incidents for handover to the incoming shift engineer.
- [ ] Log out of your user session.

---

## 23. System Maintenance
- **Database Storage:** Monitor MySQL disk usage. Ingested logs scale with transaction volume.
- **Directory Watcher Archival:** Periodically archive or compress processed logs in `backend/data/logs/watch/incoming/processed/`.
- **Database Backups:** Run scheduled daily backups of the `niB_mOnitor` database using `mysqldump`.

---

## 24. Important Operational Notes
- **Data Volume:** The system is engineered to store and query millions of logs. Always use server-side pagination and filters rather than scanning raw datasets.
- **Sensitive Data:** All customer account numbers and phone numbers are protected under Ethiopian banking confidentiality laws.
- **Simulation Environment:** The "Simulate Live" tool generates realistic sample transactions for operational validation.

---

## 25. Quick Reference

- **Dashboard URL:** `http://localhost:8080/`
- **Database:** MySQL on port `3306` (`niB_mOnitor`)
- **Backend Service:** Spring Boot on port `8080`
- **Default Ingestion Watch Folder:** `backend/data/logs/watch/incoming/`
- **Key Administrative Account:** `tiruwork` / `NibAdmin2026!`
- **NOC Operator Account:** `emeliya` / `NibOperator2026!`
- **Compliance Auditor Account:** `hilwa` / `NibAuditor2026!`

---

## 26. Conclusion
NiB Monitor provides Nib International Bank with a high-performance, unified, and compliant operations platform for log surveillance and multi-hop transaction correlation. By integrating noise suppression, automated multi-hop tracing, audited PII governance, AI-assisted operations, and an ultra-fast luxury fintech interface, the platform empowers NOC engineers and bank operators to resolve system incidents rapidly while upholding regulatory standards.
