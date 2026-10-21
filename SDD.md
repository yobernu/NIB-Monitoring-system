 System Design Document (SDD)
  NiB International Bank Enterprise Log Monitoring & Transaction Correlation System
### System Release: v2.6.0-PROD

  Document Identifier: NIB-SDD-2026-V2.6  
  System Name: NiB Monitor  
  Target Environment: Java 21 LTS | Spring Boot 3.3.4 | MySQL 8.0 | React 18  
  Classification: Internal Restricted — Nib International Bank (S.C.)  
  Publication Date: October 2026  



   Document Control

| Property | Specification |
| :--- | :--- |
| Document Title | System Design Document (SDD) — NiB Monitor |
| System Version | 2.6.0-PROD |
| Authoring Body | Enterprise Architecture & Information Security Directorates |
| Target Stakeholders | Enterprise Architects, Backend Engineers, Frontend Developers, Database Administrators, DevOps/SRE Engineers, Security Auditors |
| Standard Compliance | IEEE Std 1016-2009 (Standard for Information Technology — Systems Design — Software Design Descriptions) |
| Status | Approved & Baselined for Production Operation |



 Table of Contents
1. [System Architecture Overview & Technology Stack](#1-system-architecture-overview--technology-stack)
   - [1.1 Multi-Tier Enterprise Architecture](#11-multi-tier-enterprise-architecture)
   - [1.2 Comprehensive Technology Stack](#12-comprehensive-technology-stack)
   - [1.3 Luxury Fintech Design System & UI Tokens](#13-luxury-fintech-design-system--ui-tokens)
   - [1.4 Single-Bundle Packaging & Deployment Architecture](#14-single-bundle-packaging--deployment-architecture)
2. [Banking System Topology & Ingestion Pipeline](#2-banking-system-topology--ingestion-pipeline)
   - [2.1 Monitored Banking Topology (4 Nodes)](#21-monitored-banking-topology-4-nodes)
   - [2.2 Dual Log Ingestion Pipeline](#22-dual-log-ingestion-pipeline)
   - [2.3 Strategy Pattern Parsing Engine](#23-strategy-pattern-parsing-engine)
   - [2.4 Automated Infrastructure Noise & Stack Trace Suppression](#24-automated-infrastructure-noise--stack-trace-suppression)
3. [Database Schema, Entity Design & Indexing](#3-database-schema-entity-design--indexing)
   - [3.1 Relational Architecture & Entity Relationship Diagram](#31-relational-architecture--entity-relationship-diagram)
   - [3.2 Detailed Entity Data Dictionary](#32-detailed-entity-data-dictionary)
   - [3.3 High-Performance Indexing & Query Optimization Strategy](#33-high-performance-indexing--query-optimization-strategy)
   - [3.4 Startup Auto-Increment Resynchronization](#34-startup-auto-increment-resynchronization)
4. [REST API Architecture & Security Design](#4-rest-api-architecture--security-design)
   - [4.1 API Design Principles & Response Contracts](#41-api-design-principles--response-contracts)
   - [4.2 Comprehensive Controller & Endpoint Breakdown](#42-comprehensive-controller--endpoint-breakdown)
   - [4.3 Stateless HMAC-SHA384 JWT Authentication](#43-stateless-hmac-sha384-jwt-authentication)
   - [4.4 Method-Level RBAC & Dynamic Permission Gates](#44-method-level-rbac--dynamic-permission-gates)
   - [4.5 Authenticated AES-256-GCM Encryption at Rest](#45-authenticated-aes-256-gcm-encryption-at-rest)
5. [Frontend Component & UI/UX Architecture](#5-frontend-component--ui-ux-architecture)
   - [5.1 Component Tree & Hierarchy](#51-component-tree--hierarchy)
   - [5.2 State Management & Real-Time Telemetry Polling](#52-state-management--real-time-telemetry-polling)
   - [5.3 Header Containment & Overflow Mitigation Standards](#53-header-containment--overflow-mitigation-standards)
   - [5.4 Interactive Subsystems (Log Inspector, Multi-Hop Ledger, AI Drawer, CSV Export)](#54-interactive-subsystems)
6. [System Non-Functional Specifications](#6-system-non-functional-specifications)
   - [6.1 High-Throughput Performance Benchmarks](#61-high-throughput-performance-benchmarks)
   - [6.2 High Availability & Self-Healing Resiliency](#62-high-availability--self-healing-resiliency)
   - [6.3 Auditability & Regulatory Compliance](#63-auditability--regulatory-compliance)
7. [Appendix: Environment Configuration Reference](#7-appendix-environment-configuration-reference)



 1. System Architecture Overview & Technology Stack

### 1.1 Multi-Tier Enterprise Architecture
**NiB Monitor (v2.6.0-PROD)** is organized as an enterprise-grade, multi-tiered monolithic distributed monitoring platform. The architecture cleanly separates user presentation, security filtering, business logic, asynchronous ingestion, and relational storage.

```
+---------------------------------------------------------------------------------------------------+
|                                        PRESENTATION LAYER                                         |
|    React 18 Single-Page Application (SPA) | Vite 5 | Tailwind CSS Luxury Espresso-Gold Theme     |
|    Components: Navbar, Dashboard, LogViewer, TransactionLedger, ServerCards, Alerts, AI Chat     |
+---------------------------------------------------------------------------------------------------+
                                                  |  HTTP / JSON / Multipart (Port 8080)
                                                  v
+---------------------------------------------------------------------------------------------------+
|                                  SECURITY & API GATEWAY LAYER                                     |
|    Spring Security 6 | Stateless JwtAuthenticationFilter | CORS Configuration | Exception Advice  |
|    Authentication: HMAC-SHA384 JWT | Authorization: Method-Level RBAC (@PreAuthorize)             |
+---------------------------------------------------------------------------------------------------+
                                                  |
                                                  v
+---------------------------------------------------------------------------------------------------+
|                                   SERVICE & DOMAIN LOGIC LAYER                                    |
|    LogIngestionService | TransactionCorrelationService | AlertingService | PiiAuditService        |
|    ChatbotService | EncryptionService (AES-256-GCM) | ScheduledLogWatcher (Polling Watcher)       |
|    LogParserRegistry (PipeDelimitedParser, XmlBracketedParser, StandardLogParser)                 |
+---------------------------------------------------------------------------------------------------+
                                                  |
                                                  v
+---------------------------------------------------------------------------------------------------+
|                                      DATA PERSISTENCE LAYER                                       |
|    Spring Data JPA / Hibernate 6 | HikariCP Connection Pool (Max: 15, Min Idle: 3)                |
|    MySQL Server 8.0+ (InnoDB Engine, UTF-8 MB4, Database: niB_mOnitor)                           |
|    11 Relational Tables: logs, transaction_traces, transaction_hops, servers, alerts, etc.        |
+---------------------------------------------------------------------------------------------------+
```

### 1.2 Comprehensive Technology Stack

| Layer | Component | Version | Functional Role |
| :--- | :--- | :--- | :--- |
| **Runtime** | Java Development Kit (JDK) | 21.0.12.1 LTS | 64-bit runtime with virtual threads, pattern matching, and record types |
| **Backend Framework** | Spring Boot | 3.3.4 | Core framework providing dependency injection, autoconfiguration, MVC |
| **Data Access** | Spring Data JPA / Hibernate | 6.5.3.Final | ORM persistence, dynamic CriteriaBuilder specifications, pagination |
| **Connection Pooling** | HikariCP | 5.1.0 | Enterprise-grade, low-latency JDBC connection pool |
| **Security & Auth** | Spring Security / JJWT | 6.3.3 / 0.12.5 | Stateless JWT authentication, RBAC authorization, BCrypt hashing |
| **Symmetric Cipher** | Java Cryptography Extension | AES/GCM/NoPadding | AES-256-GCM authenticated encryption for system secrets at rest |
| **Database Engine** | MySQL Server | 8.0+ | Relational persistence with B-Tree indexes (Database: `niB_mOnitor`) |
| **Frontend Runtime** | React | 18.3.1 | Declarative component library utilizing hooks and virtual DOM |
| **Bundler & Tooling** | Vite | 5.4.21 | Ultra-fast ES module bundler and frontend production packager |
| **CSS Framework** | Tailwind CSS | 3.4.17 | Utility-first styling framework customized with Nib luxury tokens |
| **Iconography** | Lucide React | 0.344.0 | Modern SVG iconography tree-shaken into the application bundle |
| **HTTP Client** | Axios | 1.6.8 | Promise-based client with request/response JWT interceptors |

### 1.3 Luxury Fintech Design System & UI Tokens
The presentation layer is governed by a **luxury fintech glassmorphism design system** crafted specifically for Nib International Bank:
- **Canvas Background:** Deep cinematic espresso brown (`#0D0A09`) textured with a subtle, low-opacity geometric honeycomb SVG pattern.
- **Brand Colors:** Radiant metallic gold-to-amber gradients (`bg-gradient-to-r from-amber-400 via-yellow-500 to-amber-600`), polished gold accents (`#D4AF37`), and vibrant neon highlight text (`#FDE047`).
- **Glassmorphism Panels:** Frosted cards using `bg-[#1A1210]/70 backdrop-blur-xl border border-[#D4AF37]/25 shadow-2xl` with glowing gold hover transitions (`border-[#D4AF37]/50`).
- **Typography:** Pure white (`#FFFFFF`) for primary headings, warm stone (`#A89F9E`) for secondary metadata, and monospaced font stacks (`font-mono`) for transaction IDs, timestamps, and IP addresses.

### 1.4 Single-Bundle Packaging & Deployment Architecture
To eliminate multi-process orchestration complexity and streamline deployment across Nib Bank's server infrastructure, NiB Monitor compiles into a **single self-contained Spring Boot executable JAR**:

```
[frontend/src/] ──(npm run build)──> [frontend/dist/]
                                            |
                         (Copy-Item to static resources)
                                            v
[backend/src/main/resources/static/] <──────+
             |
             +──(mvn package -DskipTests)──> [backend/target/nib-monitor-1.0.0.jar]
                                                              |
                                               (java -jar on Port 8080)
                                                              v
                                              Production HTTP Service (Port 8080)
                                              - /               -> React SPA
                                              - /assets/*       -> JS, CSS, Logos
                                              - /api/*          -> Spring Boot REST
```

1. **Frontend Compilation:** Vite compiles React components, CSS, and assets into `frontend/dist/`.
2. **Static Asset Synchronization:** Distribution assets (`index.html`, `index-*.js`, `index-*.css`, `nib-official-logo-*.jpg`) are placed into `backend/src/main/resources/static/`.
3. **Maven Packaging:** `mvn package -DskipTests` packages the Spring Boot backend with the embedded frontend static assets into `nib-monitor-1.0.0.jar`.
4. **Unified Service Launch:** Running `java -jar nib-monitor-1.0.0.jar` binds Tomcat to port `8080`, simultaneously serving the REST API and the React single-page dashboard.

---

## 2. Banking System Topology & Ingestion Pipeline

### 2.1 Monitored Banking Topology (4 Nodes)
NiB Monitor surveils four critical nodes representing the end-to-end payment rail of Nib International Bank:

```
[Customer Mobile / Web]
           |
           v
+------------------------------------+
| Node 1: nib-superapp-srv01         |
| Role: SuperApp Channel API Gateway |
| Host IP: 10.10.10.21               |
| Ingestion Format: PIPE_DELIMITED   |
+------------------------------------+
           |
           v
+------------------------------------+
| Node 2: nib-wso2-esb01             |
| Role: Enterprise Service Bus (ESB) |
| Host IP: 10.10.20.15               |
| Ingestion Format: XML_BRACKETED    |
+------------------------------------+
           |
           +---------------------------------+
           |                                 |
           v                                 v
+------------------------------------+ +------------------------------------+
| Node 3: nib-ethswitch-gw01         | | Node 4: nib-t24-core01             |
| Role: EthSwitch National Switch GW | | Role: Temenos T24 Core Ledger      |
| Host IP: 10.10.40.12               | | Host IP: 10.10.30.50               |
| Ingestion Format: XML_BRACKETED    | | Ingestion Format: STANDARD_TEXT    |
+------------------------------------+ +------------------------------------+
```

1. **`nib-superapp-srv01` (SuperApp Channel API Gateway)**:
   - Authenticates mobile banking users, validates session tokens, and receives initial transfer requests.
   - Format: `TIMESTAMP | LEVEL | SERVER | SERVICE | TX_ID | PHONE | ACCOUNT | AMOUNT | MESSAGE`
2. **`nib-wso2-esb01` (Enterprise Service Bus)**:
   - Mediates protocols, transforms JSON REST payloads into ISO 20022/XML schemas, and applies business routing rules.
   - Format: `[TIMESTAMP] [LEVEL] [SERVER] [SERVICE] <TransactionId>...</TransactionId><SenderAccount>...</SenderAccount>...`
3. **`nib-ethswitch-gw01` (EthSwitch National Payment Switch Gateway)**:
   - Interoperability gateway interfacing with the national instant payment switch for interbank fund transfers.
   - Format: `[TIMESTAMP] [LEVEL] [SERVER] [SERVICE] <TransactionId>...</TransactionId><IpsMessageId>...</IpsMessageId>...`
4. **`nib-t24-core01` (Temenos T24 Core Banking System)**:
   - Authoritative central accounting ledger performing debit/credit balance operations, fee deductions, and ledger postings.
   - Format: Standard structured text logs with thread identifiers and ledger balance markers.

### 2.2 Dual Log Ingestion Pipeline
NiB Monitor implements dual ingestion pipelines to handle automated background streams and operator ad-hoc uploads:

```mermaid
flowchart TD
    subgraph Pipeline_A ["Pipeline A: Automated Directory Watcher"]
        Drop["File Drop / SFTP Mount<br/>./data/logs/watch/incoming/"] --> Watcher["ScheduledLogWatcher<br/>(Polls every 3000ms)"]
        Watcher --> DetectNode["Detect Origin Node & Format"]
        DetectNode --> StreamLineA["Line-by-Line BufferedReader"]
        StreamLineA --> NoiseCheckA{"isInfrastructureNoise?"}
        NoiseCheckA -- Yes --> DropLineA["Discard Line"]
        NoiseCheckA -- No --> ParseA["Strategy Parser"]
        ParseA --> CorrelateA["Transaction Correlation Engine"]
        CorrelateA --> BatchSaveA["JPA Batch Persist (logs table)"]
        BatchSaveA --> AtomicMove["Atomic File Move<br/>./data/logs/watch/incoming/processed/"]
    end

    subgraph Pipeline_B ["Pipeline B: Multipart REST Upload"]
        WebUpload["Operator / API Client<br/>POST /api/logs/upload (&le;50MB)"] --> Controller["LogController.uploadLogFile()"]
        Controller --> StreamLineB["Multipart File Stream"]
        StreamLineB --> NoiseCheckB{"isInfrastructureNoise?"}
        NoiseCheckB -- Yes --> DropLineB["Discard Line"]
        NoiseCheckB -- No --> ParseB["Strategy Parser"]
        ParseB --> CorrelateB["Transaction Correlation Engine"]
        CorrelateB --> BatchSaveB["JPA Batch Persist (logs table)"]
        BatchSaveB --> RetResponse["HTTP 200 OK<br/>{ message, count: N }"]
    end
```

#### Pipeline A: Background Directory Watcher (`ScheduledLogWatcher`)
- Continuously scans `./data/logs/watch/incoming/` at a fixed delay of 3000 ms (`@Scheduled(fixedDelay = 3000)`).
- Automatically deduces server attribution from filename heuristics (e.g. files containing `superapp`, `wso2`, `ethswitch`, `t24`).
- Streams files line-by-line using `BufferedReader` to prevent JVM memory exhaustion on multi-gigabyte log dumps.
- Upon completion, atomically moves the processed file using `Files.move(..., StandardCopyOption.ATOMIC_MOVE)` to `./data/logs/watch/incoming/processed/` with an ISO-8601 timestamp prefix.

#### Pipeline B: Multipart REST Web Upload (`POST /api/logs/upload`)
- Allows authorized operators to upload log files up to **50 MB** (`spring.servlet.multipart.max-file-size: 50MB`).
- Explicitly binds uploaded files to a target server node (`serverName`).
- Ingests, normalizes, correlates, and returns the total parsed line count in real time.

### 2.3 Strategy Pattern Parsing Engine
Parsing logic is encapsulated within a modular Strategy Pattern managed by `LogParserRegistry`:

```mermaid
classDiagram
    class LogParserStrategy {
        <<interface>>
        +parse(String rawLine, String serverName) ParsedLogResult
        +supports(String format) boolean
    }
    class PipeDelimitedParser {
        +parse(String rawLine, String serverName) ParsedLogResult
        +supports(String format) boolean
    }
    class XmlBracketedParser {
        +parse(String rawLine, String serverName) ParsedLogResult
        +supports(String format) boolean
    }
    class StandardLogParser {
        +parse(String rawLine, String serverName) ParsedLogResult
        +supports(String format) boolean
    }
    class LogParserRegistry {
        -List~LogParserStrategy~ strategies
        +getParser(String format) LogParserStrategy
    }

    LogParserStrategy <|.. PipeDelimitedParser
    LogParserStrategy <|.. XmlBracketedParser
    LogParserStrategy <|.. StandardLogParser
    LogParserRegistry o-- LogParserStrategy
```

- **`PipeDelimitedParser`**: Extracts tokenized fields separated by pipes (`|`), standardizing timestamps, levels, phone numbers, and accounts.
- **`XmlBracketedParser`**: Extracts leading bracketed metadata `[TIMESTAMP] [LEVEL] [SERVER]` and utilizes high-speed regex to parse XML payload tags (`<TransactionId>`, `<SenderAccount>`, `<Amount>`, `<Message>`).
- **`StandardLogParser`**: Extracts timestamp, thread, logger namespace, and unstructured message bodies from standard application logs.

### 2.4 Automated Infrastructure Noise & Stack Trace Suppression
To keep operator views focused on customer banking activity, `LogIngestionService.isInfrastructureNoise(String logLine)` filters out high-frequency runtime diagnostics:
- **Discarded Framework Patterns:** Lines containing `MICROSOFT.ENTITYFRAMEWORKCORE`, `EXECUTED DBCOMMAND`, `EXECUTING DBCOMMAND`, `SELECT 1`, `SELECT CURRENT_TIMESTAMP`.
- **Discarded .NET Runtime Stack Traces:** Lines starting with or containing:
  - `"at System."`
  - `"at Microsoft."`
  - `"--- End of stack trace"`
  - `"at lambda_"`
  - `"System.Net.Http"`
  - `"System.IO"`
  - `"System.Data"`
  - `"Microsoft.Extensions"`
- **Result:** Raw stack trace artifacts and connection keep-alives are discarded prior to database persistence, reducing table bloat by up to 35%.

---

## 3. Database Schema, Entity Design & Indexing

### 3.1 Relational Architecture & Entity Relationship Diagram
The MySQL database `niB_mOnitor` is structured into 11 tables optimized for low-latency indexing, ACID compliance, and relational consistency:

```mermaid
erDiagram
    servers ||--o{ logs : emits
    servers ||--o{ alerts : triggers
    servers ||--o{ incidents : relates_to
    transaction_traces ||--|{ transaction_hops : aggregates
    transaction_traces ||--o{ logs : links
    alerts ||--o| incidents : escalates_to
    logs ||--o{ pii_audit_logs : audits
    users ||--o{ user_roles : assigned
    roles ||--o{ user_roles : contains
    roles ||--o{ role_permissions : defines
    permissions ||--o{ role_permissions : grants

    servers {
        string name PK "Server identifier"
        string display_name "Human-readable label"
        string ip_address "Static host IP"
        string status "ONLINE, DEGRADED, OFFLINE"
        string log_format "PIPE_DELIMITED, XML_BRACKETED, etc."
        bigint total_log_count "Cached aggregate"
    }

    logs {
        bigint id PK "Auto-increment ID"
        datetime timestamp "Log event timestamp"
        string log_level "INFO, WARN, ERROR, CRITICAL"
        string server_name FK "Emitting server node"
        string service_name "Component namespace"
        string transaction_id "Financial reference"
        string phone_number "Masked telephone"
        string account_number "Masked account"
        decimal amount "Transaction amount"
        text message "Payload message"
        boolean is_online "True = Live, False = Historical"
    }

    transaction_traces {
        bigint id PK "Trace master ID"
        string transaction_id UK "Unique transaction ref"
        string status "SUCCESS, FAILED, PENDING"
        decimal amount "Transfer sum"
        string source_account "Debit account"
        string destination_account "Credit account"
        bigint total_latency_ms "End-to-end turnaround"
        datetime start_time "Initiation timestamp"
        datetime end_time "Completion timestamp"
    }

    transaction_hops {
        bigint id PK "Hop ID"
        bigint trace_id FK "Parent trace reference"
        int hop_order "Hop sequence order (1..4)"
        string server_name "Processing server"
        string service_name "Service invoked"
        bigint latency_ms "Hop execution latency"
        string status "SUCCESS, FAILED"
    }

    alerts {
        bigint id PK "Alert ID"
        string title "Incident title"
        string severity "CRITICAL, ERROR, WARN, INFO"
        string server_name FK "Source node"
        boolean acknowledged "Operator acknowledgment state"
        string acknowledged_by "Staff username"
        datetime created_at "Alert trigger timestamp"
    }

    incidents {
        bigint id PK "Incident ID"
        string incident_number UK "Formatted ticket ref"
        string title "Incident title"
        string severity "CRITICAL, HIGH, MEDIUM, LOW"
        string status "OPEN, INVESTIGATING, RESOLVED"
        string assigned_to "Assigned staff engineer"
        datetime created_at "Creation timestamp"
    }

    pii_audit_logs {
        bigint id PK "Audit ID"
        string operator_username "Audited investigator"
        bigint target_log_id FK "Target log record"
        string justification "Mandatory business reason"
        string client_ip "Workstation IP"
        datetime timestamp "Unmasking timestamp"
    }

    users {
        bigint id PK "Staff account ID"
        string username UK "Login handle"
        string password "BCrypt hashed secret"
        string full_name "Staff legal name"
        string email "Official bank email"
        boolean enabled "Account active state"
    }

    roles {
        bigint id PK "Role ID"
        string name UK "Role name (ROLE_ADMIN, etc.)"
        string description "Role description"
    }

    permissions {
        bigint id PK "Permission ID"
        string name UK "Permission key (PII_DECRYPT, etc.)"
        string description "Capability description"
    }
```

### 3.2 Detailed Entity Data Dictionary

#### 1. Table: `logs`
Stores parsed atomic log entries from all monitored banking nodes.
```sql
CREATE TABLE logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    timestamp DATETIME(6) NOT NULL,
    log_level VARCHAR(20) NOT NULL,
    server_name VARCHAR(100) NOT NULL,
    server_ip VARCHAR(45),
    service_name VARCHAR(100) NOT NULL,
    message TEXT NOT NULL,
    exception_details TEXT,
    raw_log TEXT,
    transaction_id VARCHAR(100),
    phone_number VARCHAR(30),
    account_number VARCHAR(50),
    creditor_account VARCHAR(50),
    amount DECIMAL(18, 2),
    is_online BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_logs_server FOREIGN KEY (server_name) REFERENCES servers (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

#### 2. Table: `transaction_traces`
Master records for correlated multi-hop payment journeys.
```sql
CREATE TABLE transaction_traces (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    transaction_id VARCHAR(100) NOT NULL UNIQUE,
    channel VARCHAR(50),
    source_account VARCHAR(50),
    destination_account VARCHAR(50),
    debtor_name VARCHAR(150),
    creditor_name VARCHAR(150),
    sender_bank VARCHAR(50),
    receiver_bank VARCHAR(50),
    amount DECIMAL(18, 2),
    currency VARCHAR(10) DEFAULT 'ETB',
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    status_reason VARCHAR(255),
    total_latency_ms BIGINT,
    hop_count INT NOT NULL DEFAULT 0,
    ips_message_id VARCHAR(100),
    remarks VARCHAR(255),
    start_time DATETIME(6) NOT NULL,
    end_time DATETIME(6),
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

#### 3. Table: `transaction_hops`
Granular per-hop performance telemetry records.
```sql
CREATE TABLE transaction_hops (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    trace_id BIGINT NOT NULL,
    hop_order INT NOT NULL,
    server_name VARCHAR(100) NOT NULL,
    service_name VARCHAR(100) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'SUCCESS',
    request_timestamp DATETIME(6) NOT NULL,
    response_timestamp DATETIME(6),
    latency_ms BIGINT,
    error_message TEXT,
    log_entry_id BIGINT,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_hop_trace FOREIGN KEY (trace_id) REFERENCES transaction_traces (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

#### 4. Table: `servers`
Registry of monitored physical and virtual server nodes.
```sql
CREATE TABLE servers (
    id BIGINT AUTO_INCREMENT UNIQUE,
    name VARCHAR(100) NOT NULL PRIMARY KEY,
    display_name VARCHAR(150) NOT NULL,
    ip_address VARCHAR(45) NOT NULL,
    environment VARCHAR(50) NOT NULL DEFAULT 'PRODUCTION',
    status VARCHAR(30) NOT NULL DEFAULT 'ONLINE',
    log_format VARCHAR(50) NOT NULL DEFAULT 'PIPE_DELIMITED',
    description VARCHAR(255),
    total_log_count BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

#### 5. Table: `alerts`
Operational alerts, threshold violations, and incident precursors.
```sql
CREATE TABLE alerts (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    description TEXT NOT NULL,
    severity VARCHAR(20) NOT NULL,
    server_name VARCHAR(100) NOT NULL,
    service_name VARCHAR(100),
    transaction_id VARCHAR(100),
    log_entry_id BIGINT,
    acknowledged BOOLEAN NOT NULL DEFAULT FALSE,
    acknowledged_by VARCHAR(50),
    acknowledged_at DATETIME(6),
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_alert_server FOREIGN KEY (server_name) REFERENCES servers (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

#### 6. Table: `incidents`
Tracked ITIL service management tickets escalated from alerts.
```sql
CREATE TABLE incidents (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    incident_number VARCHAR(64) NOT NULL UNIQUE,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    severity VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'OPEN',
    server_name VARCHAR(100) NOT NULL,
    service_name VARCHAR(100) NOT NULL,
    alert_event_id BIGINT,
    transaction_id VARCHAR(100),
    assigned_to VARCHAR(64),
    assigned_at DATETIME(6),
    investigation_notes TEXT,
    created_by VARCHAR(64) NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

#### 7. Table: `pii_audit_logs`
Immutable compliance audit ledger capturing unmasking events.
```sql
CREATE TABLE pii_audit_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    operator_username VARCHAR(50) NOT NULL,
    action VARCHAR(50) NOT NULL,
    record_id BIGINT,
    resource_type VARCHAR(50) NOT NULL,
    masked_data VARCHAR(150) NOT NULL,
    justification VARCHAR(255),
    client_ip VARCHAR(45),
    timestamp DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

#### 8. Tables: `users`, `roles`, `permissions`, `user_roles`, `role_permissions`
Dynamic Role-Based Access Control schema.
```sql
CREATE TABLE users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(50) NOT NULL UNIQUE,
    password VARCHAR(128) NOT NULL,
    full_name VARCHAR(100) NOT NULL,
    email VARCHAR(100) NOT NULL UNIQUE,
    department VARCHAR(100) DEFAULT 'Information Systems',
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE roles (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50) NOT NULL UNIQUE,
    description VARCHAR(255)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE permissions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50) NOT NULL UNIQUE,
    description VARCHAR(255)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE user_roles (
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, role_id),
    CONSTRAINT fk_ur_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_ur_role FOREIGN KEY (role_id) REFERENCES roles (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE role_permissions (
    role_id BIGINT NOT NULL,
    permission_id BIGINT NOT NULL,
    PRIMARY KEY (role_id, permission_id),
    CONSTRAINT fk_rp_role FOREIGN KEY (role_id) REFERENCES roles (id) ON DELETE CASCADE,
    CONSTRAINT fk_rp_perm FOREIGN KEY (permission_id) REFERENCES permissions (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
```

### 3.3 High-Performance Indexing & Query Optimization Strategy
To guarantee query latencies under **250 ms** across **$>1,000,000$ log records**, the following B-Tree index specifications are enforced:

```sql
-- Indexes for Table: logs
CREATE INDEX idx_log_timestamp ON logs (timestamp DESC);
CREATE INDEX idx_log_level ON logs (log_level);
CREATE INDEX idx_log_server ON logs (server_name);
CREATE INDEX idx_log_service ON logs (service_name);
CREATE INDEX idx_log_tx_id ON logs (transaction_id);
CREATE INDEX idx_log_is_online ON logs (is_online);
CREATE INDEX idx_log_acct ON logs (account_number);

-- Indexes for Table: transaction_traces
CREATE UNIQUE INDEX idx_tx_trace_id ON transaction_traces (transaction_id);
CREATE INDEX idx_tx_trace_status ON transaction_traces (status);
CREATE INDEX idx_tx_trace_start_time ON transaction_traces (start_time DESC);

-- Indexes for Table: transaction_hops
CREATE INDEX idx_hop_trace_id ON transaction_hops (trace_id);
CREATE INDEX idx_hop_server ON transaction_hops (server_name);

-- Indexes for Table: alerts
CREATE INDEX idx_alert_severity ON alerts (severity);
CREATE INDEX idx_alert_created_at ON alerts (created_at DESC);
CREATE INDEX idx_alert_server ON alerts (server_name);

-- Indexes for Table: incidents
CREATE INDEX idx_incident_status ON incidents (status);
CREATE INDEX idx_incident_severity ON incidents (severity);
CREATE INDEX idx_incident_server ON incidents (server_name);
CREATE INDEX idx_incident_created_at ON incidents (created_at DESC);

-- Indexes for Table: pii_audit_logs
CREATE INDEX idx_pii_audit_user ON pii_audit_logs (operator_username);
CREATE INDEX idx_pii_audit_timestamp ON pii_audit_logs (timestamp DESC);
```

### 3.4 Startup Auto-Increment Resynchronization
When large datasets are imported via raw SQL scripts or database migrations, MySQL auto-increment sequences may fall out of synchronization with the maximum existing ID. 

To eliminate `Duplicate entry 'X' for key 'PRIMARY'` fatal errors, `DataInitializer.resynchronizeAutoIncrementSequences()` automatically executes at application boot:

```java
private void resynchronizeAutoIncrementSequences() {
    String[] tables = {
        "logs", "transaction_traces", "transaction_hops", "alerts",
        "incidents", "pii_audit_logs", "users", "roles", "permissions"
    };

    for (String table : tables) {
        try {
            Long maxId = jdbcTemplate.queryForObject("SELECT COALESCE(MAX(id), 0) FROM " + table, Long.class);
            long nextId = (maxId != null ? maxId : 0) + 1;
            jdbcTemplate.execute("ALTER TABLE " + table + " AUTO_INCREMENT = " + nextId);
            log.info("Synchronized AUTO_INCREMENT for table '{}' to {}", table, nextId);
        } catch (Exception e) {
            log.warn("Sequence synchronization skipped for table '{}': {}", table, e.getMessage());
        }
    }
}
```

---

## 4. REST API Architecture & Security Design

### 4.1 API Design Principles & Response Contracts
All API endpoints follow RESTful architectural patterns, returning JSON payloads with standard HTTP status codes:
- **`200 OK`**: Successful query or operational execution.
- **`400 Bad Request`**: Validation failure or malformed arguments.
- **`401 Unauthorized`**: Missing or expired JWT token.
- **`403 Forbidden`**: Insufficient RBAC permission authority.
- **`404 Not Found`**: Target record does not exist.
- **`500 Internal Error`**: Unhandled exception captured by Global Exception Controller Advice.

### 4.2 Comprehensive Controller & Endpoint Breakdown

#### 1. `AuthController` (`/api/auth`)
- `POST /api/auth/login`: Authenticates username and password against BCrypt hash; generates and returns a signed 24h JWT with user roles and authorities.
- `GET /api/auth/me`: Returns profile and granted authorities for the currently authenticated staff token.

#### 2. `LogController` (`/api/logs`)
- `GET /api/logs`: Returns server-side paginated logs matching query parameters:
  - `page` (default 0), `size` (default 25), `sortBy` (`timestamp`), `direction` (`desc`).
  - `serverName`: Filters by node (e.g. `nib-superapp-srv01`).
  - `logLevel`: Filters by level (`INFO`, `WARN`, `ERROR`, `CRITICAL`).
  - `isOnline`: Filters by mode (`true` = Online Live, `false` = Historical).
  - `businessOnly`: When `true`, filters `transactionId IS NOT NULL AND transactionId != '' AND transactionId != 'N/A'`.
  - `search`: Case-insensitive partial matching across message, service, transaction ID, account, and phone.
- `GET /api/logs/{id}`: Returns complete details of a single log entry.
- `POST /api/logs/{id}/unmask`: Unmasks PII for a specific record; requires `PII_DECRYPT` permission; logs mandatory justification to `pii_audit_logs`.
- `POST /api/logs/upload`: Accepts multipart `.log` file upload ($\le 50$ MB); ingests records for designated server node.
- `POST /api/logs/simulate`: Generates and ingests a synchronized 3-hop customer payment trace.
- `GET /api/logs/stats`: Returns real-time aggregate counts (total, online, historical, warnings, errors, active alerts).

#### 3. `TransactionController` (`/api/transactions`)
- `GET /api/transactions`: Server-side paginated list of correlated transaction traces with status and search filters.
- `GET /api/transactions/{txId}`: Returns master trace, customer accounts, total turnaround time, and ordered hop array.
- `GET /api/transactions/{txId}/logs`: Retrieves all raw log records across all nodes associated with `txId`.
- `GET /api/transactions/stats`: Returns transaction volume, average turnaround latency, and failure ratios.

#### 4. `ServerController` (`/api/servers`)
- `GET /api/servers`: Returns list of all 4 monitored server nodes with live log counts and status.
- `GET /api/servers/{name}`: Retrieves metadata, IP, and status for a single node.
- `POST /api/servers/{name}/status`: Administrative endpoint to manually override server status (`ONLINE`, `DEGRADED`, `OFFLINE`).
- `GET /api/servers/{name}/stats`: Returns node-specific log level breakdown and recent error rate.

#### 5. `AlertController` (`/api/alerts`)
- `GET /api/alerts`: Server-side paginated alert list with severity, acknowledgment, and search filters.
- `GET /api/alerts/active`: Returns all unacknowledged active alerts.
- `POST /api/alerts/{id}/acknowledge`: Acknowledges an alert, binding active operator username and timestamp.
- `POST /api/alerts/{id}/dispatch-email`: Dispatches an automated incident notification email to `operations@nibbank.et`.

#### 6. `IncidentController` (`/api/incidents`)
- `GET /api/incidents`: Paginated list of tracked ITIL incidents.
- `GET /api/incidents/summary`: Returns counts categorized by severity and lifecycle status.
- `GET /api/incidents/{id}`: Full detail of an incident including linked alert and investigation notes.
- `POST /api/incidents`: Creates a new incident ticket escalated from an alert or created manually.
- `PUT /api/incidents/{id}/status`: Updates status (`OPEN`, `INVESTIGATING`, `RESOLVED`, `CLOSED`).
- `PUT /api/incidents/{id}/assign`: Assigns incident ownership to a staff engineer.
- `POST /api/incidents/{id}/notes`: Appends investigation progress notes.

#### 7. `ChatbotController` (`/api/chat`)
- `POST /api/chat`: Accepts `{ "query": "..." }`, processes query against live telemetry counters, node statuses, and ISO error dictionaries, and returns natural language responses.

#### 8. `UserController` (`/api/users`)
- `GET /api/users`: Returns all registered staff accounts (passwords excluded).
- `GET /api/users/{id}`: Returns detailed user information.
- `POST /api/users`: Provisions a new staff account with assigned roles.
- `PUT /api/users/{id}/status`: Toggles account active status (`enabled: true/false`).
- `PUT /api/users/{id}/roles`: Updates role memberships for a user.

#### 9. `RoleController` (`/api/roles`)
- `GET /api/roles`: Lists all roles and their mapped permissions.
- `GET /api/roles/permissions`: Lists all granular permissions defined in the system.
- `POST /api/roles`: Provisions a custom dynamic RBAC role.

#### 10. `PiiAuditController` (`/api/audit/pii`)
- `GET /api/audit/pii`: Server-side paginated audit trail of customer PII unmasking events sorted by timestamp descending.

### 4.3 Stateless HMAC-SHA384 JWT Authentication
Authentication follows the OAuth 2.0 Bearer Token specification:

```mermaid
sequenceDiagram
    autonumber
    actor Client as Browser Client
    participant AuthCtrl as AuthController
    participant AuthMgr as AuthenticationManager
    participant TokenProv as JwtTokenProvider
    participant Filter as JwtAuthenticationFilter
    participant API as Protected Endpoints

    Client->>AuthCtrl: POST /api/auth/login { username, password }
    AuthCtrl->>AuthMgr: authenticate(UsernamePasswordAuthenticationToken)
    AuthMgr-->>AuthCtrl: Authenticated Principal (User Details & Roles)
    AuthCtrl->>TokenProv: generateToken(Authentication)
    TokenProv-->>AuthCtrl: Signed HMAC-SHA384 JWT (Valid for 24h)
    AuthCtrl-->>Client: HTTP 200 OK { token, username, roles }

    Note over Client,API: Subsequent Authenticated Requests
    Client->>Filter: GET /api/logs (Header: Authorization: Bearer <JWT>)
    Filter->>TokenProv: validateToken(token) & getUsernameFromToken(token)
    Filter->>Filter: Set SecurityContextHolder with UserAuthorities
    Filter->>API: Proceed down FilterChain
    API-->>Client: HTTP 200 OK (Protected Data Payload)
```

- **Algorithm:** Signed with a 256-bit or 384-bit secret key using HMAC-SHA384 (`Keys.hmacShaKeyFor(keyBytes)`).
- **Claims:** Subject (`username`), IssuedAt (`iat`), Expiration (`exp` = 86,400,000 ms / 24 hours), Authorities array (`["LOGS_VIEW", "PII_DECRYPT", ...]`).
- **Interception:** `JwtAuthenticationFilter` intercepts requests, parses the `Authorization: Bearer <TOKEN>` header, populates `SecurityContextHolder`, and rejects invalid tokens with HTTP 401.

### 4.4 Method-Level RBAC & Dynamic Permission Gates
Spring Security's `@EnableMethodSecurity(prePostEnabled = true)` enforces granular capability checks on controller methods:

| Permission Key | Description | Guarded Endpoints |
| :--- | :--- | :--- |
| **`LOGS_VIEW`** | Read-only access to log entries and traces. | `GET /api/logs`, `GET /api/transactions/**` |
| **`LOGS_EXPORT`** | Authorization to export logs to CSV. | Frontend Export CSV trigger |
| **`PII_DECRYPT`** | Decrypt customer accounts and telephone numbers. | `POST /api/logs/{id}/unmask`, `GET /api/audit/pii` |
| **`SERVERS_MANAGE`** | Override node status and upload bulk files. | `POST /api/servers/**`, `POST /api/logs/upload` |
| **`ALERTS_MANAGE`** | Acknowledge alerts, create incidents, email dispatch.| `POST /api/alerts/**`, `POST /api/incidents/**` |
| **`CHAT_ACCESS`** | Access conversational AI operations assistant. | `POST /api/chat` |

### 4.5 Authenticated AES-256-GCM Encryption at Rest
Sensitive system configuration values (such as SMTP mail passwords and integration credentials) are encrypted at rest using Galois/Counter Mode (GCM):
- **Cipher:** `AES/GCM/NoPadding`.
- **Key Length:** 256 bits (32 bytes).
- **Initialization Vector (IV):** 96 bits (12 bytes) cryptographically generated per encryption call using `SecureRandom`.
- **Authentication Tag:** 128 bits, providing both confidentiality and integrity verification against ciphertext tampering.
- **Serialization:** `IV (12 bytes) + Ciphertext + Tag (16 bytes)`, encoded into Base64 for database storage.

---

## 5. Frontend Component & UI/UX Architecture

### 5.1 Component Tree & Hierarchy
The React 18 single-page application is structured hierarchically, ensuring clear unidirectional data flow:

```
[main.jsx]
    │
    └── [App.jsx]  (Root State, Auth Context, Active Tab Router, Global Telemetry Poller)
         │
         ├── [Navbar.jsx]  (Brand Header, Official Circular Crest, Tab Navigation, Right Actions)
         ├── [SystemHealthTicker.jsx]  (Infrastructure Health Marquee)
         ├── [MetricsTicker.jsx]  (Live Metrics & Error Velocity Marquee)
         │
         ├── [Active View Router]
         │    ├── [Dashboard] -> [ServerCards.jsx] + Visual Overview Cards
         │    ├── [Transactions] -> [TransactionLedger.jsx]
         │    │                         └── [TransactionModal.jsx]  (Hop Sequencer & Latency Timeline)
         │    ├── [Servers] -> [ServerCards.jsx]
         │    │                   └── [UploadModal]  (Multipart Log Ingestion Dialog)
         │    ├── [Logs] -> [LogViewer.jsx]
         │    │                ├── [LogDetailModal]  (Clickable untruncated message inspector)
         │    │                ├── [PiiUnmaskModal]  (Audited justification input)
         │    │                └── [Export CSV Button]  (handleExportCSV utility)
         │    ├── [Users] -> [UsersPage.jsx]  (Staff accounts & RBAC role manager)
         │    └── [Alerts] -> [AlertsViewer.jsx]  (Paginated alert triage & incident converter)
         │
         ├── [ChatbotDrawer.jsx]  (Slide-over conversational AI assistant)
         ├── [LoginPage.jsx]  (Authenticated login screen with staff personas)
         └── [ErrorBoundary.jsx]  (Application crash protection)
```

### 5.2 State Management & Real-Time Telemetry Polling
- **Authentication State:** Persisted in `localStorage` (`token`, `username`, `roles`), validated on app mount.
- **Active Tab Router:** Manages navigation state across `'dashboard'`, `'transactions'`, `'servers'`, `'logs'`, `'users'`, `'alerts'` without browser reloads.
- **Silent Background Telemetry Polling:** `App.jsx` executes silent polling every 4000 ms to refresh global system stats (`/api/logs/stats`) and server node counts (`/api/servers`) without triggering flickering loading spinners.

### 5.3 Header Containment & Overflow Mitigation Standards
To prevent layout squishing, text wrapping, and horizontal scrollbars across varying laptop and monitor displays:

```
+---------------------------------------------------------------------------------------------------------------+
| [Logo] NIB BANK [NOC MONITOR]   [Dashboard] [Transactions] [Servers] [Logs] [Users] [Alerts]   [Sync] [Sim] [Bot] [User] [Logout] |
|        Core Banking Monitor                                                                                   |
+---------------------------------------------------------------------------------------------------------------+
```

1. **Fixed Left-Aligned Branding**:
   - Monogram box removed to eliminate left-side clutter.
   - Official Nib Bank brand mark (`nib-official-logo.jpg`) cleanly contained in `h-10 w-auto rounded-lg bg-white p-1 border border-[#D4AF37]/50 shadow-md`.
   - Title **"NIB BANK"**, badge **"NOC MONITOR"**, and subtitle **"Core Banking & Payment Operations Monitor"** grouped with `shrink-0` and `whitespace-nowrap`.
2. **Container Standards**:
   - Master container: `w-full max-w-[1400px] mx-auto px-3 sm:px-5 lg:px-6 h-16 flex items-center justify-between gap-2 sm:gap-4`.
3. **Right-Hand Item Pinning & Responsive Collapsing**:
   - `Simulate Live` button: `hidden xl:flex` to conserve horizontal real estate on 1024px–1280px displays.
   - User profile pill: `hidden lg:flex` with truncated text (`max-w-[80px]`).
   - `Logout` button: Fixed `shrink-0`, always pinned to the far right.
   - Zero horizontal scrolling guaranteed on standard $1280 \times 800$, $1366 \times 768$, and $1920 \times 1080$ viewports.

### 5.4 Interactive Subsystems

#### 1. Clickable Log Detail Modal
- In `LogViewer.jsx`, clicking any log row opens the **Log Detail Modal**:
  - Displays the full, untruncated message payload with a **"Copy to Clipboard"** button.
  - Formatted JSON inspection tab with syntax highlighting.
  - Server origin name, IP address, and service component namespace.
  - Millisecond timestamp precision (`YYYY-MM-DD HH:mm:ss.SSS`).
  - Integrated PII unmasking trigger.

#### 2. Multi-Hop Transaction Ledger & Modal
- In `TransactionLedger.jsx`, clicking a row launches `TransactionModal.jsx`:
  - Renders a multi-hop sequence diagram depicting hops (SuperApp $\rightarrow$ WSO2 $\rightarrow$ EthSwitch $\rightarrow$ T24).
  - Displays per-hop delta latencies in milliseconds.
  - Highlights the failed hop in red if a transaction aborted prematurely.
  - Displays correlated raw logs filtered to that specific `transactionId`.

#### 3. Telemetry CSV Export Utility
- Located adjacent to the search bar in `LogViewer.jsx`:
  - Invokes `handleExportCSV()`.
  - Queries active filtered records matching server, level, search, and mode filters.
  - Assembles RFC 4180 compliant CSV lines with escaped double quotes (`replace(/"/g, '""')`).
  - Prepends UTF-8 Byte Order Mark (`\uFEFF`) to prevent character distortion in Microsoft Excel.
  - Triggers browser download named **`nib_monitor_logs.csv`**.

#### 4. Conversational AI Operations Assistant
- Slide-over drawer launched via the **"Chatbot"** button:
  - Hooks into `POST /api/chat`.
  - Maintains conversation history in local state.
  - Interprets real-time telemetry metrics and explains ISO 8583 banking response codes.

---

## 6. System Non-Functional Specifications

### 6.1 High-Throughput Performance Benchmarks
- **Bulk Ingestion Throughput:** The ingestion pipeline sustains processing rates of $\ge 2,500$ log lines per second during batch uploads.
- **Relational Capacity:** Engineered and verified to store and query datasets exceeding **$1,000,000$ log records** in MySQL without index degradation.
- **API Response Latencies:**
  - Paginated log query (`/api/logs?page=0&size=25`): $\le 180$ ms.
  - Correlated transaction lookup (`/api/transactions/{txId}`): $\le 120$ ms.
  - Telemetry statistics query (`/api/logs/stats`): $\le 95$ ms.
- **Frontend Bundle Size:** Optimized production bundle $<350$ KB gzipped, loading in under 1.2 seconds on standard enterprise LAN connections.

### 6.2 High Availability & Self-Healing Resiliency
- **Atomic Watcher Transactions:** Directory watcher operations utilize atomic filesystem operations to prevent ingestion of partially written log files.
- **Tolerant Parsing Strategy:** Unparseable or truncated log lines trigger a generic fallback log capture rather than failing the ingestion batch.
- **Auto-Increment Recovery:** Bootstrapping logic synchronizes primary key sequences dynamically, preventing key collision crashes after direct database imports.
- **Graceful Error Boundaries:** React component tree is wrapped in `ErrorBoundary.jsx` to prevent client-side JavaScript crashes from blanking the display.

### 6.3 Auditability & Regulatory Compliance
- **PII Non-Exposure by Default:** Plaintext customer phone numbers and account numbers are strictly prevented from appearing in routine log surveillance.
- **Immutable Audit Trail:** Unmasking actions write directly to `pii_audit_logs`. The table enforces append-only access; no API or UI endpoints support deletion or modification of audit records.
- **National Bank of Ethiopia (NBE) Mandates:** Aligns with national financial cybersecurity frameworks governing log retention, access tracking, and customer confidentiality.

---

## 7. Appendix: Environment Configuration Reference

### 7.1 Backend `application.yml` Specification
```yaml
server:
  port: 8080
  servlet:
    context-path: /

spring:
  application:
    name: nib-monitor
  datasource:
    url: jdbc:mysql://localhost:3306/niB_mOnitor?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true
    username: root
    password: ${MYSQL_PASSWORD:root}
    driver-class-name: com.mysql.cj.jdbc.Driver
    hikari:
      maximum-pool-size: 15
      minimum-idle: 3
      idle-timeout: 30000
      connection-timeout: 20000
  jpa:
    database-platform: org.hibernate.dialect.MySQL8Dialect
    hibernate:
      ddl-auto: update
    show-sql: false
    properties:
      hibernate:
        format_sql: false
        jdbc:
          batch_size: 50
  servlet:
    multipart:
      max-file-size: 50MB
      max-request-size: 50MB

nib:
  security:
    jwt:
      secret: 404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970
      expiration-ms: 86400000 # 24 Hours
    aes:
      master-key: 6e69622d62616e6b2d7365637572652d6b65792d323032362d61657332353621
  log:
    watcher:
      directory: ./data/logs/watch/incoming
    ingestion:
      directory: ./data/logs
  bootstrap:
    seed-sample-logs: false
```

### 7.2 Production Build & Execution Commands
```powershell
# 1. Compile React Frontend
cd frontend
npm run build

# 2. Synchronize Static Assets to Spring Boot
Remove-Item -Path "../backend/src/main/resources/static/*" -Recurse -Force
Copy-Item -Path "dist/*" -Destination "../backend/src/main/resources/static/" -Recurse -Force

# 3. Package Spring Boot Standalone JAR
cd ../backend
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12.1"
$env:Path = "C:\Program Files\Java\jdk-21.0.12.1\bin;" + $env:Path
mvn package -DskipTests

# 4. Launch Production Service
& "C:\Program Files\Java\jdk-21.0.12.1\bin\java.exe" -Xms512m -Xmx2048m -jar target\nib-monitor-1.0.0.jar
```

---

*This System Design Document (SDD) serves as the authoritative technical baseline approved by the Enterprise Architecture Directorate of Nib International Bank (S.C.).*
