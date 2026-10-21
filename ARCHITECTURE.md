# Architectural Design Document (ADD)
## NiB International Bank Enterprise Log Monitoring & Transaction Correlation System
**Document Identifier:** NIB-ADD-2026-V1.0  
**Version:** 1.0.0  
**Status:** Approved / Architecture Baseline  
**Classification:** Internal Restricted — Nib International Bank (S.C.)  

---

## 1. Document Control & Reader Perspective

### 1.1 Target Audience
This Architectural Design Document (ADD) is written for:
- **Enterprise & Solution Architects**: To evaluate architectural coherence, scalability, boundary encapsulation, and integration topology.
- **Senior Software Engineers & Tech Leads**: To understand component relationships, design patterns, subsystem boundaries, and data flow pipelines.
- **Security & Compliance Officers**: To verify cryptographic boundaries, PII isolation, and audit trail immutability.
- **DevOps & Infrastructure Engineers**: To plan hosting environments, file drop zones, database connectivity, and deployment pipelines.

### 1.2 Cross-References & Non-Repetition
This document describes the structural design and interactions of the system. For functional and non-functional requirements, refer to [REQUIREMENTS.md](./REQUIREMENTS.md). For low-level API endpoints, code snippets, and algorithm implementations, refer to [TECHNICAL.md](./TECHNICAL.md). For end-user operational instructions, refer to [USER_GUIDE.md](./USER_GUIDE.md).

---

## 2. Architectural Overview & Design Philosophy

### 2.1 Architectural Style
The **NiB Monitor** platform is designed as a **Modular Hexagonal Monolith (Ports and Adapters)** with clear separation between ingestion adapters, domain correlation logic, persistence repositories, and presentation interfaces. 

```mermaid
flowchart TD
    subgraph ExternalSources["External Banking Server Nodes"]
        S1["nib-superapp-srv01<br/>(Mobile & Web Channels)"]
        S2["nib-wso2-esb01<br/>(Enterprise Service Bus)"]
        S3["nib-ethswitch-gw01<br/>(EthSwitch Interbank Gateway)"]
        S4["nib-t24-core01<br/>(Temenos Core Banking)"]
    end

    subgraph IngestionBoundary["Ingestion & Normalization Layer"]
        Watcher["ScheduledLogWatcher<br/>(Fixed Interval Polling)"]
        UploadCtrl["LogController (Upload Adapter)<br/>(Multipart 50MB HTTP)"]
        ParserRegistry["LogParserRegistry<br/>(Strategy Selector)"]
        Parsers["Parsers:<br/>• PipeDelimitedParser<br/>• XmlBracketedParser<br/>• StandardLogParser"]
    end

    subgraph CoreEngine["Core Domain & Correlation Engine"]
        IngestService["LogIngestionService"]
        CorrService["TransactionCorrelationService<br/>(Multi-Hop Assembly & Latency)"]
        PiiService["PiiAuditService<br/>(Masking & Compliance)"]
        AlertService["AlertingService<br/>(Anomaly Detection)"]
    end

    subgraph PersistenceLayer["Data Access & Storage Layer"]
        SpringData["Spring Data JPA / Hibernate"]
        Hikari["HikariCP Connection Pool"]
        MySQL[("MySQL 8.0 Engine<br/>Database: niB_mOnitor")]
    end

    subgraph PresentationLayer["Presentation & Delivery Layer"]
        RestAPI["Spring Boot REST API<br/>(/api/logs, /api/transactions, etc.)"]
        ReactSPA["React 18 SPA (Vite + Tailwind CSS)<br/>(Luxury Nib Bank Theme)"]
    end

    S1 & S2 & S3 & S4 -->|Directory Drop / Log Emission| Watcher
    S1 & S2 & S3 & S4 -->|Direct Operator Upload| UploadCtrl
    Watcher & UploadCtrl --> IngestService
    IngestService --> ParserRegistry
    ParserRegistry --> Parsers
    Parsers --> IngestService
    IngestService --> CorrService
    IngestService --> PiiService
    IngestService --> AlertService
    IngestService & CorrService & PiiService & AlertService --> SpringData
    SpringData --> Hikari --> MySQL
    SpringData --> RestAPI
    RestAPI <-->|JSON over HTTP / JWT Bearer| ReactSPA
```

### 2.2 Key Architectural Tenets
1. **Decoupled Ingestion Strategy**: Log sources vary in format (pipe-delimited, XML, structured core text). The ingestion layer abstracts formatting via the **Strategy Pattern**, isolating core domain services from downstream log mutation.
2. **Zero Ingestion Data Loss**: Unparseable lines or malformed payloads are safely recorded as fallback structured logs rather than aborting the pipeline.
3. **Defense-in-Depth Privacy**: PII is masked before reaching presentation tiers; unmasking requires cryptographic auditing and justified authorization.
4. **Separation of Operational Concerns**: High-frequency infrastructure logs are physically stored alongside business logs, but logically decoupled via query specifications to prevent telemetry drowning.
5. **Deterministic Multi-Hop Sequencing**: Cross-server transactions are correlated using unique `transactionId` references, mapping hops into an ordered execution timeline.

---

## 3. Subsystem Breakdown

### 3.1 Ingestion & Normalization Subsystem
The ingestion subsystem provides dual intake paths for banking telemetry:
- **Asynchronous File Watcher (`ScheduledLogWatcher`)**: Periodically monitors configured drop directories (`./logs/incoming`, `./data/logs/watch/incoming`, `C:/nib_logs/incoming`). It automatically discovers server names from folder hierarchies or file prefixes, feeds files to `LogIngestionService`, and atomically renames processed files into a timestamped `processed/` directory.
- **Synchronous Multipart Ingress (`LogController`)**: Accepts HTTP file uploads up to 50MB, targeted to specific server nodes for immediate troubleshooting.
- **Parser Registry (`LogParserRegistry`)**: Maintains active parser implementations:
  - `PipeDelimitedParser`: Handles SuperApp customer transactions and channel exceptions.
  - `XmlBracketedParser`: Extracts bracketed metadata and XML payload tags from WSO2 ESB and EthSwitch messages.
  - `StandardLogParser`: Extracts timestamps, threads, levels, and messages from Temenos T24 ledger outputs.

### 3.2 Distributed Transaction Correlation Subsystem
The `TransactionCorrelationService` assembles fragmented logs into unified financial journey records:
- **Trace Master Record (`TransactionTrace`)**: Represents the end-to-end transaction lifecycle, tracking channel source, customer account, telephone number, monetary amount, currency, and total duration.
- **Hop Records (`TransactionHop`)**: Represents intermediate execution at a specific banking node, tracking hop order (1 to 4), server name, service name, latency in milliseconds, and status (`SUCCESS` or `FAILED`).
- **Hop Sequencing Logic**:
  $$\text{Hop 1: SuperApp} \longrightarrow \text{Hop 2: WSO2 ESB} \longrightarrow \text{Hop 3: EthSwitch IPS} \longrightarrow \text{Hop 4: Temenos T24}$$
- **Latency Calculation**: Computes individual hop execution time ($\Delta t_{\text{hop}}$) and overall transaction turnaround time ($\Delta t_{\text{total}} = t_{\text{end}} - t_{\text{start}}$).

```mermaid
sequenceDiagram
    autonumber
    participant App as Nib SuperApp
    participant ESB as WSO2 ESB
    participant IPS as EthSwitch Gateway
    participant T24 as Temenos T24 Core
    participant Engine as NiB Monitor Ingestion & Correlation
    participant DB as MySQL Database

    App->>Engine: Ingest Hop 1 Log (SuperApp Ingress, TxID: TX-9001)
    Engine->>DB: Create TransactionTrace (TX-9001, Status: IN_FLIGHT, Hop 1)
    
    ESB->>Engine: Ingest Hop 2 Log (WSO2 Mediation, TxID: TX-9001)
    Engine->>DB: Add Hop 2 to Trace TX-9001 (Compute Hop 1->2 Latency)
    
    IPS->>Engine: Ingest Hop 3 Log (EthSwitch Interbank, TxID: TX-9001)
    Engine->>DB: Add Hop 3 to Trace TX-9001 (Compute Hop 2->3 Latency)
    
    T24->>Engine: Ingest Hop 4 Log (T24 Ledger Debit, TxID: TX-9001)
    Engine->>DB: Add Hop 4; Mark Trace TX-9001 as SUCCESS (Compute Total Latency)
```

### 3.3 Privacy & Cryptographic Audit Subsystem
- **Data Masking at Presentation Boundary**: The `LogEntryDTO` and `PiiAuditService` enforce automated masking for phone numbers (e.g., `+2519****5678`) and account numbers (e.g., `7000****4321`).
- **Audited Unmasking Pipeline**: Operators with `PII_DECRYPT` permission who request full details must submit a justification string. The `PiiAuditService` records an immutable audit log (`PiiAuditLog`) capturing the operator's identity, IP address, timestamp, justification, and record snapshot prior to returning the decrypted/unmasked values.
- **Secret Encryption at Rest**: Sensitive application secrets (e.g. SMTP credentials) are protected using AES-256-GCM via `EncryptionService`.

```mermaid
sequenceDiagram
    autonumber
    participant User as Compliance Auditor / NOC Operator
    participant UI as React Frontend (LogViewer)
    participant API as PiiAuditController / LogController
    participant Service as PiiAuditService
    participant DB as MySQL (pii_audit_logs & logs)

    User->>UI: Clicks "Eye" Unmask Icon on Log Record #1085
    UI->>User: Displays Modal: "Enter Business Justification"
    User->>UI: Enters "Customer dispute case #88412" & Confirms
    UI->>API: POST /api/logs/1085/unmask { justification: "Customer dispute..." }
    API->>Service: unmaskLogPii(1085, username, justification, ip)
    Service->>DB: Insert immutable record into pii_audit_logs
    Service->>API: Return unmasked { phone: "+251911234567", account: "700084380207" }
    API->>UI: Send unmasked payload
    UI->>User: Renders full account and phone number in UI modal
```

### 3.4 Data Access & Persistence Subsystem
- **Engine**: MySQL 8.0+ exclusively with database name `niB_mOnitor`.
- **Object-Relational Mapping (ORM)**: Spring Data JPA built on Hibernate 6.5.
- **Connection Management**: HikariCP connection pool configured for high concurrency (15 maximum connections, 3 idle minimum, 20-second connection timeout).
- **Primary Key Integrity**: All entity IDs utilize `@GeneratedValue(strategy = GenerationType.IDENTITY)`. At application startup, `DataInitializer` executes an auto-increment resynchronization against all relational tables to ensure sequence stability.

---

## 4. Logical Component Architecture

The backend logical structure is partitioned into cohesive packages:

```
com.nibbank.monitor
├── config/             # Spring Security, JPA, HikariCP, and DataInitializer
├── controller/         # REST Controllers (Auth, Logs, Transactions, Servers, Roles, Users)
│   └── dto/            # Data Transfer Objects & Request Models
├── entity/             # JPA Entities (LogEntry, TransactionTrace, User, Role, etc.)
├── repository/         # Spring Data JPA Repositories
├── security/           # JWT Filter, Token Provider, UserDetailsService
└── service/            # Core business domain logic
    ├── parser/         # Strategy interfaces and parser implementations
    └── ...             # Correlation, Ingestion, PII Audit, Alerting, Chatbot
```

The frontend presentation tier is built as an enterprise React Single-Page Application (SPA):

```
frontend/src/
├── api/                # Axios HTTP client with JWT interceptors
├── components/         # High-cohesion UI components
│   ├── BeeLogo.jsx            # Animated Nib Bank mascot
│   ├── ChatbotDrawer.jsx      # AI operational assistant
│   ├── LoginPage.jsx          # Secure authentication screen
│   ├── LogViewer.jsx          # Telemetry grid & Business-Only toggle
│   ├── MetricsTicker.jsx      # Telemetry KPI counters
│   ├── Navbar.jsx             # Top bar navigation & logout
│   ├── ServerCards.jsx        # Server node cards & manual uploader
│   ├── SystemHealthTicker.jsx # Node uptime & health summary
│   ├── TransactionModal.jsx   # Multi-hop trace visualizer
│   └── UsersPage.jsx          # Staff directory & dynamic role creator
├── App.jsx             # State orchestration & background polling loop
├── main.jsx            # React root mount
└── index.css           # Tailwind CSS directives & luxury styling
```

---

## 5. Architectural Decision Records (ADR)

Addressing Principle 5 (*Record a Rationale*), the design decisions governing NiB Monitor are recorded below:

### ADR-01: Strategy Pattern for Log Parsing
- **Context**: The banking architecture emits heterogeneous log layouts (Pipe-delimited from SuperApp, XML from ESB and Gateway, free-form text from T24).
- **Decision**: Implement the `LogParser` interface across `PipeDelimitedParser`, `XmlBracketedParser`, and `StandardLogParser`, orchestrated by `LogParserRegistry`.
- **Rationale**: Isolates normalization logic from file handling and database persistence. New banking channels (e.g. ATM switch, POS gateway) can be onboarded simply by registering a new parser class without modifying core ingestion services.

### ADR-02: Scheduled Directory Polling with Atomic Archiving
- **Context**: Banking core nodes often run in restricted networks with outbound HTTP disabled, precluding push-based webhook ingestion.
- **Decision**: Provide an automated `@Scheduled` directory scanner that moves processed files to a timestamped `processed/` folder using atomic `Files.move`.
- **Rationale**: File-drop mechanisms via SFTP/NFS mounts represent the standard, auditable integration protocol in legacy banking. Moving files prevents duplicate ingestion while preserving an offline forensic audit trail.

### ADR-03: In-Memory Multi-Hop Correlation using Correlation Keys
- **Context**: Financial transactions flow across 4 disparate servers. Logs arrive out of strict order due to network buffer variations.
- **Decision**: Correlate records asynchronously by querying or instantiating a `TransactionTrace` based on `transactionId`, appending hops dynamically as logs arrive.
- **Rationale**: Eliminates the need for heavy distributed tracing agents (like OpenTelemetry or Zipkin) on legacy core systems (T24), leveraging the existing banking business transaction reference.

### ADR-04: Separation of Business vs Infrastructure Logs via Query Specification
- **Context**: Infrastructure logging (e.g. SQL queries, framework lifecycle traces) generates over 95% of total log volume (over 1.6 million records in the system).
- **Decision**: Engineer a `businessOnly` filter parameter on `/api/logs` using JPA CriteriaBuilder, checking `cb.isNotNull(root.get("transactionId"))` and `transactionId != 'N/A'`.
- **Rationale**: Allows operators during outages to filter out infrastructure noise with a single click, reducing query payload size and focusing immediate attention on business transactions.

### ADR-05: Relational MySQL 8.0 Persistence with Identity Generation
- **Context**: High-volume log ingestion requires reliable persistence, acid compliance, and sequence predictability.
- **Decision**: Exclusively configure MySQL 8.0 (`niB_mOnitor`) with `GenerationType.IDENTITY` and automated startup sequence alignment.
- **Rationale**: Embedded databases (H2) fail under millions of persistent records and lack true production compliance. MySQL provides robust relational integrity, composite index optimization, and full compatibility with enterprise banking backup procedures.

### ADR-06: Unified Packaging (Embedded SPA in Spring Boot JAR)
- **Context**: Deploying separate frontend and backend servers complicates enterprise release governance in restricted banking data centers.
- **Decision**: Compile the React frontend via Vite and package the resulting static assets into `src/main/resources/static/` within the executable Spring Boot JAR.
- **Rationale**: Simplifies production deployment to a single artifact (`nib-monitor-1.0.0.jar`), eliminates CORS complexities in production, and guarantees frontend-backend version parity.

---

## 6. Security Architecture & Threat Model

| Threat / Risk | Architectural Countermeasure |
| :--- | :--- |
| **Unauthorized Telemetry Access** | Spring Security with Stateless JWT Filter; all requests require valid signed bearer token. |
| **Customer Data Leakage in Logs** | PII masking applied by default at the service/DTO boundary. |
| **Repudiation of Customer PII Access** | Mandatory justification submission and immutable logging to `pii_audit_logs`. |
| **Privilege Escalation** | Dynamic RBAC enforced at endpoint level via role-permission mapping. |
| **Compromised Storage Secrets** | Application secrets at rest encrypted using AES-256-GCM authenticated cipher. |
| **Denial of Service via Huge Uploads** | Spring multipart upload size constrained to 50MB with streaming buffer consumption. |

---

## 7. Architectural Review Checklist

This architecture has been reviewed and certified against the following criteria:
- [x] **Subsystem Decoupling**: Ingestion, correlation, and presentation layers are independently maintainable.
- [x] **Regulatory Alignment**: Fully conforms to National Bank of Ethiopia data masking directives.
- [x] **Scalability Verified**: Tested and verified against over 1.6 million log records with sub-second response times.
- [x] **Fail-Safe Ingestion**: Malformed lines are quarantined without crashing the file watcher or blocking legitimate logs.
