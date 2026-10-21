# Requirements Analysis Document (RAD)
## NiB International Bank Enterprise Log Monitoring & Transaction Correlation System
### System Release: v2.6.0-PROD

**Document Identifier:** NIB-RAD-2026-V2.6  
**System Name:** NiB Monitor  
**Target Environment:** Java 21 LTS | Spring Boot 3.3.4 | MySQL 8.0 | React 18  
**Classification:** Internal Restricted — Nib International Bank (S.C.)  
**Publication Date:** October 2026  

---

## Document Control

| Property | Specification |
| :--- | :--- |
| **Document Title** | Requirements Analysis Document (RAD) — NiB Monitor |
| **System Version** | 2.6.0-PROD |
| **Authoring Body** | Enterprise Architecture & Information Security Directorates |
| **Target Stakeholders** | NOC Operations Engineers, Tier-2/3 Support Specialists, Compliance Officers, Systems Administrators, Solution Architects |
| **Standard Compliance** | IEEE Std 830-1998 (Recommended Practice for Software Requirements Specifications) / ISO/IEC/IEEE 29148:2018 |
| **Status** | Approved & Baselined for Production Operation |

---

## Table of Contents
1. [Executive Summary & Project Scope](#1-executive-summary--project-scope)
   - [1.1 Executive Summary](#11-executive-summary)
   - [1.2 Business Context & Problem Statement](#12-business-context--problem-statement)
   - [1.3 Project Scope & Core Business Objectives](#13-project-scope--core-business-objectives)
   - [1.4 System Operational Boundaries & Monitored Topology](#14-system-operational-boundaries--monitored-topology)
2. [User Personas & Operational Stakeholders](#2-user-personas--operational-stakeholders)
   - [2.1 Persona 1: Network Operations Center (NOC) Operator](#21-persona-1-network-operations-center-noc-operator)
   - [2.2 Persona 2: System & Security Administrator](#22-persona-2-system--security-administrator)
   - [2.3 Persona 3: Compliance & Risk Auditor](#23-persona-3-compliance--risk-auditor)
   - [2.4 Persona 4: Tier-2 / Tier-3 Support Specialist](#24-persona-4-tier-2--tier-3-support-specialist)
3. [Functional Requirements (FR)](#3-functional-requirements-fr)
   - [3.1 FR-1: Centralized Heterogeneous Log Ingestion Engine](#31-fr-1-centralized-heterogeneous-log-ingestion-engine)
   - [3.2 FR-2: Distributed Multi-Hop Transaction Tracing & Latency Correlation](#32-fr-2-distributed-multi-hop-transaction-tracing--latency-correlation)
   - [3.3 FR-3: Intelligent Business Transaction Filtering & Noise Suppression](#33-fr-3-intelligent-business-transaction-filtering--noise-suppression)
   - [3.4 FR-4: Customer PII Protection & Audited Cryptographic Unmasking](#34-fr-4-customer-pii-protection--audited-cryptographic-unmasking)
   - [3.5 FR-5: Telemetry CSV Report Export Utility](#35-fr-5-telemetry-csv-report-export-utility)
   - [3.6 FR-6: Operational Alerting & Incident Escalation Management](#36-fr-6-operational-alerting--incident-escalation-management)
   - [3.7 FR-7: Infrastructure Monitoring & Live Transaction Simulation](#37-fr-7-infrastructure-monitoring--live-transaction-simulation)
   - [3.8 FR-8: Integrated Conversational AI Operations Assistant](#38-fr-8-integrated-conversational-ai-operations-assistant)
4. [Non-Functional Requirements (NFR)](#4-non-functional-requirements-nfr)
   - [4.1 NFR-1: Security & Regulatory Governance](#41-nfr-1-security--regulatory-governance)
   - [4.2 NFR-2: Performance & High Throughput](#42-nfr-2-performance--high-throughput)
   - [4.3 NFR-3: Reliability, Availability & Fault Tolerance](#43-nfr-3-reliability-availability--fault-tolerance)
   - [4.4 NFR-4: Maintainability, Portability & Deployment Architecture](#44-nfr-4-maintainability-portability--deployment-architecture)
5. [Detailed Use Cases & Operational Workflows](#5-detailed-use-cases--operational-workflows)
   - [5.1 Use Case UC-01: End-to-End Interbank Transaction Triage](#51-use-case-uc-01-end-to-end-interbank-transaction-triage)
   - [5.2 Use Case UC-02: Audited PII Unmasking During Customer Dispute](#52-use-case-uc-02-audited-pii-unmasking-during-customer-dispute)
   - [5.3 Use Case UC-03: Bulk Log File Ingestion via Watcher & Web Uploader](#53-use-case-uc-03-bulk-log-file-ingestion-via-watcher--web-uploader)
   - [5.4 Use Case UC-04: Alert Triage, Acknowledgment, and NOC Email Escalation](#54-use-case-uc-04-alert-triage-acknowledgment-and-noc-email-escalation)
   - [5.5 Use Case UC-05: Conversational AI Telemetry Querying](#55-use-case-uc-05-conversational-ai-telemetry-querying)
   - [5.6 Use Case UC-06: Telemetry Audit CSV Export](#56-use-case-uc-06-telemetry-audit-csv-export)
6. [Data Model & Schema Requirements](#6-data-model--schema-requirements)
   - [6.1 Entity Relationship Overview](#61-entity-relationship-overview)
   - [6.2 Core Entity Specifications](#62-core-entity-specifications)
7. [Verification, Traceability & Acceptance Criteria](#7-verification-traceability--acceptance-criteria)
   - [7.1 Requirements Traceability Matrix](#71-requirements-traceability-matrix)
   - [7.2 Acceptance Criteria & Operational Sign-Off](#72-acceptance-criteria--operational-sign-off)

---

## 1. Executive Summary & Project Scope

### 1.1 Executive Summary
Nib International Bank (S.C.) operates a mission-critical digital financial infrastructure delivering high-velocity services to millions of retail, commercial, and institutional clients across Ethiopia. The platform processes interbank payments, mobile transfers, ATM settlements, and core ledger postings continuously.

**NiB Monitor (v2.6.0-PROD)** is an enterprise-grade, full-stack log monitoring, telemetry surveillance, and distributed multi-hop transaction correlation platform. It unifies detached, heterogeneous logs into a single, high-performance operational pane of glass, featuring automated noise suppression, field-level customer data protection, incident lifecycle management, CSV telemetry export, and a conversational AI assistant.

### 1.2 Business Context & Problem Statement
Before the deployment of NiB Monitor, bank operations faced significant technical friction:
1. **Disparate Log Formats & Server Silos**: Logs were scattered across distinct physical and virtual machines in incompatible formats (pipe-delimited, raw XML fragments, standard core banking output). When payment degradations occurred, engineers spent hours manually SSH-ing into individual servers to grep logs.
2. **Elevated Mean Time to Resolution (MTTR)**: Lack of automated multi-hop transaction correlation hindered cross-system root-cause analysis, making it difficult to pinpoint whether an interbank transfer failed at the channel gateway, enterprise middleware, national switch, or central accounting ledger.
3. **Data Privacy & Regulatory Non-Compliance Risks**: Raw logs frequently exposed customer account numbers and phone numbers in plaintext, creating severe compliance risks under National Bank of Ethiopia (NBE) financial confidentiality and data protection directives.
4. **Telemetric Noise Overload**: Background infrastructure logs (Hibernate ORM queries, thread pool keep-alives, SQL boundaries, .NET runtime stack traces) overwhelmed operations desks, obscuring critical business failures.

### 1.3 Project Scope & Core Business Objectives
NiB Monitor addresses these challenges by achieving the following enterprise requirements:
- **Centralized Ingestion**: Continuous background directory ingestion and multipart REST upload ($\le 50$ MB) with automated format detection.
- **End-to-End Multi-Hop Tracing**: Dynamic linking of distinct server events using globally unique transaction identifiers (`transactionId`), computing per-hop execution latencies and end-to-end processing times.
- **Intelligent Noise Filtering**: Dynamic database query specifications that suppress technical framework noise and expose customer financial transactions (7000-series accounts).
- **PII Governance & Immutable Auditing**: Default field masking for sensitive customer accounts and phone numbers, backed by audited, justification-enforced unmasking workflows logged to an immutable ledger (`pii_audit_logs`).
- **Telemetry Exportability**: Fast, RFC 4180-compliant CSV report exports with UTF-8 BOM encoding for external reconciliation.
- **Incident Escalation**: Real-time alert surfacing, operator acknowledgment, automated ticket generation, and SMTP escalation to the central operations gateway (`operations@nibbank.et`).
- **AI-Assisted Operations**: Integrated conversational AI assistant capable of analyzing system health, interpreting error codes, and expediting incident triage.
- **Luxury Fintech User Experience**: High-performance, responsive React 18 interface styled with an espresso-and-gold glassmorphism design system (`#0D0A09` canvas, `#D4AF37` metallic gold).

### 1.4 System Operational Boundaries & Monitored Topology
The platform monitors four strategic enterprise nodes representing the primary payment path of Nib International Bank:

```
+---------------------------------------------------------------------------------------------------+
|                                  NiB Bank Core Banking Topology                                   |
+-------------------+-----------------------+------------------+------------------+-----------------+
| Node Identifier   | Node Display Name     | IP Address       | Log Format       | Critical Function|
+-------------------+-----------------------+------------------+------------------+-----------------+
| nib-superapp-srv01| SuperApp API Gateway  | 10.10.10.21      | PIPE_DELIMITED   | Channel Ingress |
| nib-wso2-esb01    | Enterprise Service Bus| 10.10.20.15      | XML_BRACKETED    | ESB Mediation   |
| nib-ethswitch-gw01| EthSwitch IPS Gateway | 10.10.40.12      | XML_BRACKETED    | National Switch |
| nib-t24-core01    | Temenos T24 Core      | 10.10.30.50      | STANDARD_TEXT    | Central Ledger  |
+-------------------+-----------------------+------------------+------------------+-----------------+
```

```mermaid
graph LR
    User([Customer SuperApp]) --> Node1["1. nib-superapp-srv01<br/>(API Gateway Ingress)"]
    Node1 --> Node2["2. nib-wso2-esb01<br/>(Enterprise Service Bus)"]
    Node2 --> Node3["3. nib-ethswitch-gw01<br/>(EthSwitch National Switch)"]
    Node2 --> Node4["4. nib-t24-core01<br/>(Temenos Core Ledger)"]
    
    Node1 -.-> Ingestion["Central Ingestion Engine"]
    Node2 -.-> Ingestion
    Node3 -.-> Ingestion
    Node4 -.-> Ingestion
    Ingestion --> DB[("MySQL 8.0<br/>(niB_mOnitor)")]
    DB --> Dashboard["NiB Monitor Operations Console<br/>(http://localhost:8080)"]
```

---

## 2. User Personas & Operational Stakeholders

The system enforces Dynamic Role-Based Access Control (RBAC) to ensure strict separation of operational duties:

### 2.1 Persona 1: Network Operations Center (NOC) Operator
- **Representative User:** `emeliya` (Emeliya Abraham — NOC & Integration Operations)
- **Assigned Role:** `ROLE_OPERATOR`
- **Permissions:** `LOGS_VIEW`, `LOGS_EXPORT`, `SERVERS_MANAGE`, `ALERTS_MANAGE`, `CHAT_ACCESS`
- **Primary Goals:**
  - Surveil real-time node availability, system uptime, and log velocity.
  - Isolate failed or degraded transactions using the "Business Transactions Only" filter.
  - Acknowledge incoming operational alerts and convert critical breaches into tracked incidents.
  - Trigger live transaction simulations to verify telemetry ingestion pipelines.
  - Export filtered log datasets for shift handover documentation.

### 2.2 Persona 2: System & Security Administrator
- **Representative Users:** `tiruwork` (Tiruwork — Executive Security & IT), `admin` (Root Administrator)
- **Assigned Role:** `ROLE_ADMIN`
- **Permissions:** Full unrestricted permissions (`LOGS_VIEW`, `LOGS_EXPORT`, `SERVERS_MANAGE`, `PII_DECRYPT`, `ALERTS_MANAGE`, `CHAT_ACCESS`, plus User & Role Management)
- **Primary Goals:**
  - Provision and maintain staff accounts, assign dynamic security roles, toggle user access status.
  - Configure server node metadata, manage storage thresholds, override node operational statuses.
  - Maintain encryption keyrings, database auto-increment sequences, and ingestion directories.
  - Perform unmasking of customer PII during escalated security incident investigations.

### 2.3 Persona 3: Compliance & Risk Auditor
- **Representative User:** `hilwa` (Hilwa Bahru — Risk & Compliance Audit)
- **Assigned Role:** `ROLE_AUDITOR`
- **Permissions:** `LOGS_VIEW`, `PII_DECRYPT`
- **Primary Goals:**
  - Review historical logs for suspected fraud, unauthorized access attempts, or compliance violations.
  - Request justified, audited PII unmasking for disputed customer transactions.
  - Inspect the immutable `pii_audit_logs` ledger to verify regulatory compliance under NBE mandates.
  - Ensure zero unauthorized exposure of banking secrets across operations desks.

### 2.4 Persona 4: Tier-2 / Tier-3 Support Specialist
- **Representative User:** `taye` (Taye — Customer Support & Incident Desk)
- **Assigned Role:** `ROLE_SUPPORT`
- **Permissions:** `LOGS_VIEW`, `CHAT_ACCESS`
- **Primary Goals:**
  - Look up customer transfer statuses using transaction references (`TX-NIB-...`).
  - Consult the conversational AI assistant to interpret technical error messages and ISO return codes.
  - Verify if a customer's payment succeeded at the core ledger without exposing plaintext PII.

---

## 3. Functional Requirements (FR)

### 3.1 FR-1: Centralized Heterogeneous Log Ingestion Engine
- **FR-1.1 (Directory Watcher):** The system shall include an automated background directory monitoring service (`ScheduledLogWatcher`) executing every 3000 ms. It must continuously scan `./data/logs/watch/incoming/`, automatically detect incoming `.log` and `.txt` files, attribute the origin node from the directory path or filename, ingest records line-by-line, and atomically archive processed files to `./data/logs/watch/incoming/processed/` with an immutable timestamp prefix.
- **FR-1.2 (Multipart Web Ingestion):** The system shall expose a secure multipart HTTP endpoint (`POST /api/logs/upload`) accepting file payloads up to 50 MB, attributing the contents to a specified server node, and returning the count of ingested lines.
- **FR-1.3 (Heterogeneous Parsing Strategies):** The ingestion pipeline shall implement the Strategy Pattern to parse three distinct formats:
  1. *Pipe-Delimited Strategy:* `TIMESTAMP | LEVEL | SERVER | SERVICE | TX_ID | PHONE | ACCOUNT | AMOUNT | MESSAGE` (SuperApp Channel API).
  2. *Bracketed XML Strategy:* `[TIMESTAMP] [LEVEL] [SERVER] [SERVICE] <TransactionId>...</TransactionId><SenderAccount>...</SenderAccount>...` (WSO2 ESB & EthSwitch IPS).
  3. *Standard Text Strategy:* Timestamp, level, thread identifier, component, and message payload (Temenos T24 Core Banking).
- **FR-1.4 (Infrastructure Noise & Stack Trace Suppression):** The ingestion engine shall actively identify and drop raw runtime noise, specifically discarding lines containing or starting with:
  - `"at System."`
  - `"at Microsoft."`
  - `"--- End of stack trace"`
  - `"at lambda_"`
  - `"System.Net.Http"`
  - `"System.IO"`
  - `"System.Data"`
  - `"Microsoft.Extensions"`

### 3.2 FR-2: Distributed Multi-Hop Transaction Tracing & Latency Correlation
- **FR-2.1 (Correlation Engine):** The system shall automatically correlate log events across all four nodes sharing an identical financial `transactionId`.
- **FR-2.2 (Hop Sequence & Latency Calculation):** The correlation engine shall record each processing hop in `transaction_hops`, sequencing nodes (SuperApp $\rightarrow$ WSO2 $\rightarrow$ EthSwitch $\rightarrow$ T24), calculating per-hop delta latency in milliseconds, and recording overall end-to-end processing turnaround time in `transaction_traces`.
- **FR-2.3 (Transaction Ledger & Drill-Down Modal):** The web console shall feature a dedicated **Transactions** view with server-side pagination, search, status filtering, and an interactive **Transaction Detail Modal** visualizing the hop timeline, execution latencies, and correlated raw logs.

### 3.3 FR-3: Intelligent Business Transaction Filtering & Noise Suppression
- **FR-3.1 (Business Transactions Only Query):** The Log Viewer shall provide a dedicated **"Business Transactions Only"** toggle switch. When enabled, the backend shall apply a JPA dynamic specification filtering `transactionId IS NOT NULL AND transactionId != '' AND transactionId != 'N/A'`.
- **FR-3.2 (7000-Series Verification):** The filter shall ensure that records displayed represent genuine customer banking actions conforming to Nib Bank's standard **7000-series account numbers** (e.g. `700084380207`).
- **FR-3.3 (Mode Filtering):** The Log Viewer shall support mode selection:
  - `ALL`: Complete log repository.
  - `ONLINE`: Live active records ingested during current monitoring sessions.
  - `HISTORY`: Baseline historical system dumps.

### 3.4 FR-4: Customer PII Protection & Audited Cryptographic Unmasking
- **FR-4.1 (Default Masking):** The system shall mask sensitive customer account numbers and telephone numbers by default across all UI views, JSON API responses, and standard logs:
  - Account numbers: `7000****0207`
  - Phone numbers: `+2519****0207`
- **FR-4.2 (Role-Restricted Unmasking):** Unmasking shall be strictly restricted to users possessing the `PII_DECRYPT` permission (`ROLE_ADMIN` and `ROLE_AUDITOR`).
- **FR-4.3 (Regulatory Authorization Dialog):** When unmasking is initiated, the UI shall present an authorization modal requiring a non-empty business justification (e.g., dispute ticket number).
- **FR-4.4 (Immutable Audit Ledger):** Every unmasking action shall execute `POST /api/logs/{id}/unmask` and record an immutable entry in the `pii_audit_logs` table capturing operator username, timestamp, client IP, target log ID, and justification. Unmasking logs shall be accessible via `GET /api/audit/pii` and protected against deletion or modification.

### 3.5 FR-5: Telemetry CSV Report Export Utility
- **FR-5.1 (UI Trigger):** The Log Viewer shall provide an **"Export CSV"** button styled in the gold-and-espresso theme located adjacent to the filter toolbar.
- **FR-5.2 (Dynamic Export Generation):** When clicked, the utility shall fetch the active filtered dataset (matching active server, level, search, and mode parameters) and compile a RFC 4180-compliant `.csv` file.
- **FR-5.3 (Encoding & Filename):** The export shall prepend a UTF-8 Byte Order Mark (`\uFEFF`) to ensure Microsoft Excel compatibility and trigger a browser download titled **`nib_monitor_logs.csv`** containing headers: `Timestamp`, `Level`, `Source`, `Service`, `Transaction ID`, `Customer Info (PII)`, `Status`, and `Message`.

### 3.6 FR-6: Operational Alerting & Incident Escalation Management
- **FR-6.1 (Threshold Monitoring):** The system shall detect operational anomalies (e.g., node status degradations, critical log bursts $>5$ events/min, transaction latencies $>3500$ ms) and generate `AlertEvent` records categorized into `CRITICAL`, `ERROR`, `WARNING`, and `INFO`.
- **FR-6.2 (Server-Side Paginated Table):** The **Alerts** view shall render records using server-side pagination (`page`, `size`) with severity and acknowledgment filters, preventing browser DOM freezing.
- **FR-6.3 (Operator Acknowledgment):** Operators shall have the ability to acknowledge active alerts (`POST /api/alerts/{id}/acknowledge`), logging their username and updating the unacknowledged counter badge in the navigation bar.
- **FR-6.4 (Incident Ticket Conversion & Email Dispatch):** Operators can convert critical alerts into tracked incidents (`POST /api/incidents`) and trigger immediate email dispatch (`POST /api/alerts/{id}/dispatch-email`) to the central operations desk (`operations@nibbank.et`).

### 3.7 FR-7: Infrastructure Monitoring & Live Transaction Simulation
- **FR-7.1 (Node Surveillance):** The **Servers** view shall monitor the health, IP addresses, CPU utilization, memory allocation, and total ingested log counts for all four banking nodes.
- **FR-7.2 (Real-Time Tickers):** The top dashboard shall feature:
  - `SystemHealthTicker`: Indicating global infrastructure health, online server ratios, and warning flags.
  - `MetricsTicker`: Continuously scrolling live telemetry counters (Total Logs, Error Rates, Active Alerts, Average Latency).
- **FR-7.3 (Live Simulation Engine):** The system shall provide an on-demand simulation trigger (`POST /api/logs/simulate` or "Simulate Live" button) injecting a synchronized 3-hop customer payment transaction to verify ingestion and correlation pipelines.

### 3.8 FR-8: Integrated Conversational AI Operations Assistant
- **FR-8.1 (Slide-Over Drawer):** The web dashboard shall feature a collapsible AI Chatbot drawer launched from the top navigation bar.
- **FR-8.2 (Conversational Engine):** The assistant shall hook into `POST /api/chat`, allowing operators to submit natural language inquiries regarding active node statuses, error code explanations, unmasking compliance policies, and incident resolution recommendations.

---

## 4. Non-Functional Requirements (NFR)

### 4.1 NFR-1: Security & Regulatory Governance
- **NFR-1.1 (Encryption at Rest):** All system configuration secrets, credentials, and sensitive parameters must be stored using authenticated **AES-256-GCM** encryption with 128-bit authentication tags and unique initialization vectors (IV).
- **NFR-1.2 (Stateless Authentication):** User authentication shall be managed via stateless JSON Web Tokens (JWT) signed using **HMAC-SHA384**, configured with a 24-hour expiration window.
- **NFR-1.3 (RBAC Enforcement):** Every REST endpoint must be protected by Spring Security 6 method-level authorization checking specific authorities (e.g., `hasAuthority('PII_DECRYPT')`).
- **NFR-1.4 (PII Governance):** Under National Bank of Ethiopia consumer protection mandates, plain customer account and phone numbers must never be stored in browser storage, unmasked without authorization, or leaked in error responses.

### 4.2 NFR-2: Performance & High Throughput
- **NFR-2.1 (Ingestion Capacity):** The system must support ingesting and indexing bulk datasets exceeding **1,000,000 log records** in MySQL without memory starvation or service degradation.
- **NFR-2.2 (Query Latency):** Paginated log and alert API requests (`/api/logs`, `/api/alerts`) must return responses within $\le 250$ ms under standard database load.
- **NFR-2.3 (DOM Responsiveness):** The frontend must utilize clean pagination (15–25 rows per chunk) and memoized rendering to guarantee zero DOM lag or main thread freezing.
- **NFR-2.4 (Connection Pooling):** Database interactions must be managed through HikariCP with a maximum pool size of 15 connections and a minimum idle threshold of 3.

### 4.3 NFR-3: Reliability, Availability & Fault Tolerance
- **NFR-3.1 (High Availability):** The monitoring service must maintain $99.9\%$ operational uptime during core banking hours.
- **NFR-3.2 (Atomic File Ingestion):** The background directory watcher must perform atomic file move operations (`Files.move`) to prevent double-processing or corruption of log files.
- **NFR-3.3 (Fault-Tolerant Parsing):** Ingestion must be resilient to corrupt or malformed log lines. Unparseable lines shall fall back to generic log capture without aborting batch transactions.
- **NFR-3.4 (Self-Healing Sequences):** Application boot logic (`DataInitializer`) must automatically resynchronize database auto-increment counters across primary tables to prevent primary key collisions after bulk loads.

### 4.4 NFR-4: Maintainability, Portability & Deployment Architecture
- **NFR-4.1 (Single-Bundle Packaging):** The application must be compilable into a single self-contained executable Spring Boot JAR file (`nib-monitor-1.0.0.jar`) serving compiled React 18 production assets from `BOOT-INF/classes/static/`.
- **NFR-4.2 (Zero Client Footprint):** The user interface must be 100% web-based, requiring no local desktop installation or browser extensions, fully compatible with Chromium browsers (Google Chrome, Microsoft Edge) and Mozilla Firefox.
- **NFR-4.3 (Java 21 Standards):** Source code must compile against Java 21 LTS utilizing pattern matching, record types, and modern Spring Boot 3.3 standards.

---

## 5. Detailed Use Cases & Operational Workflows

### 5.1 Use Case UC-01: End-to-End Interbank Transaction Triage
- **Primary Actor:** NOC Operator (`emeliya`)
- **Trigger:** Customer reports a failed transfer or NOC observes a spike in T24 errors.
- **Pre-Conditions:** Operator is authenticated with `ROLE_OPERATOR`.
- **Main Flow:**
  1. Operator navigates to the **Transactions** view.
  2. Operator enters the transaction reference (e.g. `TX-LIVE-8693`) in the search bar.
  3. The system queries `GET /api/transactions?search=TX-LIVE-8693` and displays matching traces.
  4. Operator clicks the transaction row to launch the **Transaction Detail Modal**.
  5. The modal displays:
     - Hop 1: `nib-superapp-srv01` (Transfer Request Initiated, Latency: 12 ms, Status: OK).
     - Hop 2: `nib-wso2-esb01` (XML Payload Transformation, Latency: 45 ms, Status: OK).
     - Hop 3: `nib-t24-core01` (Core Ledger Debit, Latency: 180 ms, Status: FAILED - "Insufficient Funds").
  6. Operator identifies the exact breakdown point at T24 and records findings in the triage log.
- **Post-Conditions:** Root cause is identified without manual server logins.

### 5.2 Use Case UC-02: Audited PII Unmasking During Customer Dispute
- **Primary Actor:** Compliance Auditor (`hilwa`) or Administrator (`tiruwork`)
- **Trigger:** Customer disputes a debit, requiring verification of account identity.
- **Pre-Conditions:** User holds `PII_DECRYPT` permission.
- **Main Flow:**
  1. Auditor locates the disputed transaction log in **Logs** view.
  2. The account is displayed as `7000****0207`.
  3. Auditor clicks the **Eye / Unmask** icon.
  4. The system renders the **PII Regulatory Authorization Dialog**.
  5. Auditor inputs formal justification: *"Dispute Investigation Ticket #CR-88219"*.
  6. Auditor clicks **"Authorize & Unmask"**.
  7. Client dispatches `POST /api/logs/{id}/unmask` with justification payload.
  8. Backend verifies authorization, decrypts the record, writes an immutable audit record to `pii_audit_logs`, and returns plaintext values (`700084380207` / `+251911234567`).
  9. Auditor verifies customer identity against the core ledger.
- **Post-Conditions:** Data is accessed in full compliance with NBE audit mandates.

```mermaid
sequenceDiagram
    autonumber
    actor Auditor as Compliance Auditor (hilwa)
    participant UI as React Modal Interface
    participant Controller as LogController (/api/logs/{id}/unmask)
    participant AuditSvc as PiiAuditService
    participant DB as MySQL (logs / pii_audit_logs)

    Auditor->>UI: Click Unmask Icon on Log Record #1042
    UI->>Auditor: Present Authorization Dialog
    Auditor->>UI: Submit Justification ("Ticket #CR-88219")
    UI->>Controller: POST /api/logs/1042/unmask (JWT Bearer)
    Controller->>Controller: Check authority PII_DECRYPT
    Controller->>AuditSvc: unmaskAndAudit(logId, justification, username)
    AuditSvc->>DB: INSERT INTO pii_audit_logs (operator, reason, ip, time)
    AuditSvc->>DB: SELECT unmasked account & phone from logs WHERE id=1042
    DB-->>AuditSvc: Plaintext customer credentials
    AuditSvc-->>Controller: Unmasked Data DTO
    Controller-->>UI: HTTP 200 OK { accountNumber, phoneNumber }
    UI-->>Auditor: Display unmasked credentials in secure view
```

### 5.3 Use Case UC-03: Bulk Log File Ingestion via Watcher & Web Uploader
- **Primary Actor:** System Administrator (`tiruwork`) or Automated Cron Agent
- **Trigger:** Bulk end-of-day log exports from Temenos T24 must be indexed.
- **Main Flow (Method A - Directory Watcher for Large Files):**
  1. Administrator drops a 450 MB log file (`t24_trans_eod.log`) into `./data/logs/watch/incoming/`.
  2. `ScheduledLogWatcher` detects the new file within 3000 ms.
  3. Watcher determines the server is `nib-t24-core01` from filename heuristics.
  4. Watcher streams the file line-by-line, invoking `LogIngestionService`.
  5. Strategy parser normalizes entries, checks for noise, and persists records in batches.
  6. File is moved to `./data/logs/watch/incoming/processed/20261004_130000_t24_trans_eod.log`.
- **Main Flow (Method B - Web Uploader for Files $\le 50$ MB):**
  1. Administrator navigates to **Servers** view in the web dashboard.
  2. Clicks **"Upload Log File"** on the `nib-wso2-esb01` server card.
  3. Selects local file `wso2-carbon-gateway.log` (15 MB).
  4. Clicks **"Upload & Process"**.
  5. UI uploads file via `POST /api/logs/upload` with multipart encoding.
  6. Server responds with HTTP 200 and total parsed record count.
  7. Telemetry tickers and log table refresh immediately.

### 5.4 Use Case UC-04: Alert Triage, Acknowledgment, and NOC Email Escalation
- **Primary Actor:** NOC Operator (`emeliya`)
- **Trigger:** Latency on EthSwitch Gateway exceeds 3500 ms, generating a `CRITICAL` alert.
- **Main Flow:**
  1. Operator notices crimson glowing badge `[3]` in the **Alerts** navigation tab.
  2. Operator switches to the **Alerts** view.
  3. Locates alert: *"High Latency Threshold Violation on nib-ethswitch-gw01"*.
  4. Clicks **"Acknowledge"** $\rightarrow$ `POST /api/alerts/{id}/acknowledge`.
  5. The alert displays: *"Acknowledged by emeliya at 13:10:45"*.
  6. Clicks **"Convert to Incident"** $\rightarrow$ creates a high-priority incident ticket.
  7. Clicks **"Dispatch Email"** $\rightarrow$ `POST /api/alerts/{id}/dispatch-email`.
  8. Spring Boot JavaMail dispatches HTML alert payload to `operations@nibbank.et`.
- **Post-Conditions:** Incident is officially registered and routed to standby engineers.

### 5.5 Use Case UC-05: Conversational AI Telemetry Querying
- **Primary Actor:** Tier-2 / Tier-3 Support Specialist (`taye`)
- **Trigger:** Operator requires rapid insight into system error rates during peak volume.
- **Main Flow:**
  1. Operator clicks the **"Chatbot"** button in the top navigation header.
  2. The slide-over **AI Assistant Drawer** opens.
  3. Operator types: *"What is the current error count across all servers?"*
  4. System dispatches `POST /api/chat` with query payload.
  5. Backend `ChatbotService` inspects real-time telemetry metrics and returns:
     > *"Across all 4 core banking nodes, there are currently 7,805 ERROR events and 22,443 WARN events out of 710,214 total logs. Node `nib-ethswitch-gw01` accounts for 62% of recent timeouts."*
  6. Operator requests error code breakdown: *"Explain error ISO-91"*.
  7. Assistant clarifies: *"ISO 8583 Response Code 91 indicates 'System Error / Destination Switch Inoperative'. Verify socket connectivity on EthSwitch Gateway."*

### 5.6 Use Case UC-06: Telemetry Audit CSV Export
- **Primary Actor:** Compliance Auditor (`hilwa`) or NOC Operator (`emeliya`)
- **Trigger:** External compliance request for all `ERROR` logs recorded on `nib-superapp-srv01`.
- **Main Flow:**
  1. User navigates to **Logs** view.
  2. Sets Server Filter: `nib-superapp-srv01`.
  3. Sets Level Filter: `ERROR`.
  4. Clicks **"Export CSV"** button.
  5. System retrieves filtered records and compiles RFC 4180 CSV rows.
  6. Browser automatically triggers download of `nib_monitor_logs.csv`.
  7. User opens file in Microsoft Excel; UTF-8 BOM guarantees perfect column formatting without text mangling.

---

## 6. Data Model & Schema Requirements

### 6.1 Entity Relationship Overview
The relational architecture in MySQL (`niB_mOnitor`) maintains strict data integrity across operational and security domains:

```mermaid
erDiagram
    SERVER_NODE ||--o{ LOG_ENTRY : emits
    SERVER_NODE ||--o{ ALERT_EVENT : triggers
    TRANSACTION_TRACE ||--|{ TRANSACTION_HOP : contains
    TRANSACTION_TRACE ||--o{ LOG_ENTRY : correlates
    ALERT_EVENT ||--o| INCIDENT : escalates_to
    LOG_ENTRY ||--o{ PII_AUDIT_LOG : audits
    USER }|--|{ ROLE : assigned_to
    ROLE }|--|{ PERMISSION : grants

    SERVER_NODE {
        string name PK
        string ip_address
        string status
        string environment
        string log_format
        bigint total_log_count
    }

    LOG_ENTRY {
        bigint id PK
        datetime timestamp
        string log_level
        string server_name FK
        string service_name
        string transaction_id
        string phone_number
        string account_number
        decimal amount
        text message
        boolean is_online
    }

    TRANSACTION_TRACE {
        bigint id PK
        string transaction_id UK
        string status
        decimal amount
        string source_account
        string destination_account
        bigint total_latency_ms
        datetime start_time
        datetime end_time
    }

    TRANSACTION_HOP {
        bigint id PK
        bigint trace_id FK
        string server_name
        int hop_order
        bigint latency_ms
        string status
    }

    ALERT_EVENT {
        bigint id PK
        string title
        string severity
        string server_name FK
        boolean acknowledged
        string acknowledged_by
        datetime created_at
    }

    PII_AUDIT_LOG {
        bigint id PK
        string operator_username
        string client_ip
        bigint target_log_id FK
        text justification
        datetime timestamp
    }
```

### 6.2 Core Entity Specifications

| Table Name | Primary Purpose | Key Fields & Indexing |
| :--- | :--- | :--- |
| **`logs`** | Stores normalized log records across all banking nodes. | `id` (PK, Auto-Inc), `timestamp` (Indexed), `server_name` (Indexed), `log_level` (Indexed), `transaction_id` (Indexed), `account_number`, `phone_number`, `is_online`. |
| **`transaction_traces`** | Master records for correlated multi-hop payment journeys. | `id` (PK), `transaction_id` (Unique, Indexed), `status`, `amount`, `source_account`, `destination_account`, `total_latency_ms`. |
| **`transaction_hops`** | Individual processing stages belonging to a transaction trace. | `id` (PK), `trace_id` (FK), `server_name`, `hop_order`, `latency_ms`, `status`. |
| **`server_nodes`** | Master catalog of monitored banking topology nodes. | `name` (PK), `ip_address`, `status` (`ONLINE`/`DEGRADED`/`OFFLINE`), `log_format`, `environment`. |
| **`alerts`** | Operational warnings, threshold breaches, and error spikes. | `id` (PK), `title`, `severity` (`CRITICAL`/`ERROR`/`WARN`/`INFO`), `server_name`, `acknowledged` (Boolean), `acknowledged_by`. |
| **`incidents`** | Formally tracked IT service management tickets. | `id` (PK), `incident_number` (Unique), `title`, `severity`, `status` (`OPEN`/`INVESTIGATING`/`RESOLVED`), `assigned_to`. |
| **`pii_audit_logs`** | Regulatory compliance audit trail for customer data unmasking. | `id` (PK), `operator_username`, `target_log_id`, `justification`, `client_ip`, `timestamp`. Immutable. |
| **`users`** | Authorized staff accounts. | `id` (PK), `username` (Unique), `password` (BCrypt), `email`, `department`, `enabled` (Boolean). |
| **`roles`** | Dynamic RBAC role definitions. | `id` (PK), `name` (Unique, e.g. `ROLE_ADMIN`), `description`. |
| **`permissions`** | Granular authorization keys. | `id` (PK), `name` (Unique, e.g. `PII_DECRYPT`), `description`. |

---

## 7. Verification, Traceability & Acceptance Criteria

### 7.1 Requirements Traceability Matrix

| Requirement ID | Functional Area | Verification Method | Associated Endpoints / Assets | Target Role |
| :--- | :--- | :--- | :--- | :--- |
| **FR-1.1** | Directory Watcher | Automated File Drop Test | `./data/logs/watch/incoming/` | System / Automated |
| **FR-1.2** | Web Log Upload | Multipart HTTP Verification | `POST /api/logs/upload` | `ROLE_OPERATOR`, `ROLE_ADMIN` |
| **FR-1.3** | Parser Strategies | Multi-Format Unit/Integration Tests | `LogParserRegistry.java` | System |
| **FR-1.4** | Noise Filtering | Stack Trace Drop Inspection | `LogIngestionService.java` | System |
| **FR-2.1** | Multi-Hop Correlation | End-to-End Trace Verification | `GET /api/transactions/{txId}` | All Roles |
| **FR-2.2** | Latency Calculation | Automated Hop Delta Test | `TransactionCorrelationService.java` | All Roles |
| **FR-3.1** | Business Filter | UI Toggle & JPA Criteria Test | `GET /api/logs?businessOnly=true` | All Roles |
| **FR-4.1** | PII Default Masking | UI Grid Inspection & API Assertions | `GET /api/logs` | All Roles |
| **FR-4.2** | Audited Unmasking | Security Perm & Audit Log Check | `POST /api/logs/{id}/unmask` | `ROLE_AUDITOR`, `ROLE_ADMIN` |
| **FR-5.1** | CSV Report Export | Browser File Download & RFC Check | `nib_monitor_logs.csv` | `ROLE_OPERATOR`, `ROLE_ADMIN` |
| **FR-6.1** | Alert Generation | Threshold Breach Emulation | `GET /api/alerts` | `ROLE_OPERATOR`, `ROLE_ADMIN` |
| **FR-6.4** | Email Dispatch | SMTP Mail Receiver Verification | `POST /api/alerts/{id}/dispatch-email` | `ROLE_OPERATOR`, `ROLE_ADMIN` |
| **FR-7.2** | Live Simulation | On-Demand Trigger Verification | `POST /api/logs/simulate` | All Roles |
| **FR-8.1** | AI Chatbot | Conversational Prompt Verification | `POST /api/chat` | `ROLE_OPERATOR`, `ROLE_SUPPORT` |

### 7.2 Acceptance Criteria & Operational Sign-Off
To achieve formal acceptance under v2.6.0-PROD:
1. **Zero Data Leakage:** 100% of customer phone and account numbers must be masked by default in standard queries.
2. **Audit Immutability:** 100% of unmasking requests must create an immutable record in `pii_audit_logs`.
3. **Correlation Integrity:** Multi-hop transactions must sequence hops in chronological order without missing intermediate stages.
4. **Export Accuracy:** CSV exports must open in spreadsheet software without garbled characters or misplaced columns.
5. **Noise Suppression:** Zero infrastructure framework stack traces (e.g. `at System.Net.Http...`) shall be stored in `logs`.
6. **Packaging Compliance:** The entire application must package and execute from a single standalone JAR (`mvn package -DskipTests`) on port 8080.

---

*This Requirements Analysis Document (RAD) has been formally baselined and approved by the Enterprise Architecture Directorate of Nib International Bank (S.C.) for production operations.*
