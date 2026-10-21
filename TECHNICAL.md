# Technical Reference & Developer Guide
## NiB International Bank Enterprise Log Monitoring & Transaction Correlation System
**Document Identifier:** NIB-TECH-2026-V1.0  
**Version:** 1.0.0  
**Target Audience:** Backend Developers, Frontend Engineers, DevOps Engineers, Database Administrators  
**Classification:** Internal Restricted — Nib International Bank (S.C.)  

---

## 1. Document Control & Reader Perspective

This Technical Reference provides low-level design details, database schemas, algorithm implementations, and API documentation for engineers building, extending, or maintaining **NiB Monitor**. 

- For high-level business goals and requirements, consult [REQUIREMENTS.md](./REQUIREMENTS.md).
- For subsystem boundaries, architectural patterns, and ADRs, consult [ARCHITECTURE.md](./ARCHITECTURE.md).
- For end-user operational guides and troubleshooting, consult [USER_GUIDE.md](./USER_GUIDE.md).

---

## 2. Technology Stack & Runtime Matrix

| Layer | Component | Version | Description |
| :--- | :--- | :--- | :--- |
| **Runtime** | Java Development Kit (JDK) | 21.0.12.1 LTS | 64-bit LTS Runtime with modern virtual threads & pattern matching |
| **Framework** | Spring Boot | 3.3.4 | Core enterprise microservices framework |
| **Data Access** | Spring Data JPA / Hibernate | 6.5.3.Final | Relational mapping, CriteriaBuilder specifications |
| **Connection Pool**| HikariCP | 5.1.0 | High-performance enterprise JDBC connection pooling |
| **Security** | Spring Security / JJWT | 6.3.3 / 0.12.5 | Stateless JWT authentication, BCrypt password hashing |
| **Database** | MySQL Server | 8.0+ | Exclusive relational persistence engine (Database: `niB_mOnitor`) |
| **Frontend** | React | 18.3.1 | Declarative component UI library |
| **Build Tool (FE)**| Vite | 5.4.21 | High-speed frontend bundler and asset pipeline |
| **Styling** | Tailwind CSS | 3.4.17 | Utility-first CSS with custom Nib Bank luxury tokens |
| **Icons** | Lucide React | 0.344.0 | Modern SVG icon set |
| **HTTP Client** | Axios | 1.6.8 | Promise-based HTTP client with authorization interceptors |

---

## 3. Database Schema & Data Dictionary

The MySQL database `niB_mOnitor` consists of 11 relational tables optimized for fast indexing, ACID compliance, and relational consistency.

### 3.1 Entity Relationship Diagram

```mermaid
erDiagram
    users ||--o{ user_roles : has
    roles ||--o{ user_roles : assigned_to
    roles ||--o{ role_permissions : contains
    permissions ||--o{ role_permissions : assigned_to

    transaction_traces ||--o{ transaction_hops : contains
    logs ||--o| transaction_hops : correlates_to
    servers ||--o{ logs : emits

    users ||--o{ pii_audit_logs : performs
    alerts }o--|| servers : associated_with
```

### 3.2 Data Dictionary

#### 3.2.1 Table: `logs`
Stores parsed atomic log entries from all monitored banking nodes.
```sql
CREATE TABLE logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    timestamp DATETIME(6) NOT NULL,
    log_level VARCHAR(20) NOT NULL,           -- INFO, WARN, ERROR, CRITICAL
    server_name VARCHAR(100) NOT NULL,        -- nib-superapp-srv01, nib-wso2-esb01, etc.
    service_name VARCHAR(100),                -- AuthFilter, TransferMediator, CorePosting
    transaction_id VARCHAR(100),              -- Financial reference (TX-NIB-...)
    phone_number VARCHAR(50),                 -- Customer telephone (+2519...)
    account_number VARCHAR(50),               -- Customer bank account (7000...)
    amount DECIMAL(15,2),                     -- Transaction amount in ETB
    currency VARCHAR(10) DEFAULT 'ETB',
    message TEXT NOT NULL,                    -- Diagnostic log narrative
    exception_details LONGTEXT,               -- Stack trace or error payload
    source_file VARCHAR(255),                 -- Ingested file origin
    is_online BOOLEAN NOT NULL DEFAULT TRUE,  -- TRUE = Real-time stream, FALSE = Historical archive
    raw_log TEXT,                             -- Original unmodified log line
    channel VARCHAR(50)                       -- SUPERAPP, USSD, INTERNET_BANKING
);
CREATE INDEX idx_logs_timestamp ON logs(timestamp);
CREATE INDEX idx_logs_server_name ON logs(server_name);
CREATE INDEX idx_logs_log_level ON logs(log_level);
CREATE INDEX idx_logs_transaction_id ON logs(transaction_id);
```

#### 3.2.2 Table: `transaction_traces`
Encapsulates correlated end-to-end customer financial journeys.
```sql
CREATE TABLE transaction_traces (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    transaction_id VARCHAR(100) NOT NULL UNIQUE,
    channel VARCHAR(50),
    source_account VARCHAR(50),
    phone_number VARCHAR(50),
    amount DECIMAL(15,2),
    currency VARCHAR(10) DEFAULT 'ETB',
    status VARCHAR(30) NOT NULL,              -- IN_FLIGHT, SUCCESS, FAILED
    start_time DATETIME(6) NOT NULL,
    end_time DATETIME(6),
    total_latency_ms BIGINT,
    failure_reason TEXT
);
CREATE INDEX idx_trace_status ON transaction_traces(status);
```

#### 3.2.3 Table: `transaction_hops`
Represents execution stages at individual banking server hops.
```sql
CREATE TABLE transaction_hops (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    trace_id BIGINT NOT NULL,
    hop_order INT NOT NULL,                   -- 1: SuperApp, 2: WSO2, 3: EthSwitch, 4: T24
    server_name VARCHAR(100) NOT NULL,
    service_name VARCHAR(100),
    request_timestamp DATETIME(6),
    response_timestamp DATETIME(6),
    latency_ms BIGINT,
    status VARCHAR(30) NOT NULL,              -- SUCCESS, FAILED, TIMEOUT
    error_message TEXT,
    log_entry_id BIGINT,
    CONSTRAINT fk_hop_trace FOREIGN KEY (trace_id) REFERENCES transaction_traces(id) ON DELETE CASCADE
);
CREATE INDEX idx_hops_trace_id ON transaction_hops(trace_id);
```

#### 3.2.4 Table: `pii_audit_logs`
Immutable compliance audit trail tracking all PII access and unmasking actions.
```sql
CREATE TABLE pii_audit_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    operator_username VARCHAR(100) NOT NULL,
    action VARCHAR(50) NOT NULL,              -- UNMASK_CUSTOMER_PII
    record_id BIGINT NOT NULL,
    resource_type VARCHAR(50) NOT NULL,       -- LOG_ENTRY, TRANSACTION_TRACE
    masked_data VARCHAR(255),                 -- Snapshot of masked info
    justification TEXT NOT NULL,              -- Business reason submitted by operator
    client_ip VARCHAR(50),                    -- Requesting network IP address
    timestamp DATETIME(6) NOT NULL            -- Immutable audit timestamp
);
CREATE INDEX idx_pii_audit_operator ON pii_audit_logs(operator_username);
CREATE INDEX idx_pii_audit_timestamp ON pii_audit_logs(timestamp);
```

#### 3.2.5 Tables: `users`, `roles`, `permissions` (RBAC)
```sql
CREATE TABLE permissions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50) NOT NULL UNIQUE,         -- LOGS_VIEW, PII_DECRYPT, etc.
    description VARCHAR(255)
);

CREATE TABLE roles (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50) NOT NULL UNIQUE,         -- ROLE_ADMIN, ROLE_OPERATOR, etc.
    description VARCHAR(255)
);

CREATE TABLE role_permissions (
    role_id BIGINT NOT NULL,
    permission_id BIGINT NOT NULL,
    PRIMARY KEY (role_id, permission_id),
    CONSTRAINT fk_rp_role FOREIGN KEY (role_id) REFERENCES roles(id) ON DELETE CASCADE,
    CONSTRAINT fk_rp_permission FOREIGN KEY (permission_id) REFERENCES permissions(id) ON DELETE CASCADE
);

CREATE TABLE users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(100) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL,           -- BCrypt hash
    full_name VARCHAR(150) NOT NULL,
    email VARCHAR(150),
    department VARCHAR(100),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(6) NOT NULL
);

CREATE TABLE user_roles (
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, role_id),
    CONSTRAINT fk_ur_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_ur_role FOREIGN KEY (role_id) REFERENCES roles(id) ON DELETE CASCADE
);
```

---

## 4. Ingestion & Parser Implementation

### 4.1 Parser Strategy Pattern
Log ingestion utilizes the Strategy Pattern via `com.nibbank.monitor.service.parser.LogParser`:

```java
public interface LogParser {
    boolean canParse(String line);
    ParsedLogResult parse(String rawLine, String fallbackServer);
    String getFormatName();
}
```

### 4.2 Parser Implementations & Regular Expressions

#### 1. `PipeDelimitedParser` (`PIPE_DELIMITED`)
Ingests Nib SuperApp API gateway logs.
- **Pattern Matcher**:
  ```java
  // Format: TIMESTAMP | LEVEL | SERVER | SERVICE | TX_ID | PHONE | ACCOUNT | AMOUNT | MESSAGE [| EXCEPTION]
  String[] parts = rawLine.split("\\|");
  ```
- **Field Mapping**:
  - `parts[0]` -> `timestamp` (`yyyy-MM-dd HH:mm:ss.SSS`)
  - `parts[1]` -> `logLevel` (`INFO`, `WARN`, `ERROR`, `CRITICAL`)
  - `parts[2]` -> `serverName` (`nib-superapp-srv01`)
  - `parts[3]` -> `serviceName` (`SuperAppChannelGateway`)
  - `parts[4]` -> `transactionId`
  - `parts[5]` -> `phoneNumber`
  - `parts[6]` -> `accountNumber`
  - `parts[7]` -> `amount`
  - `parts[8]` -> `message`
  - `parts[9]` (optional) -> `exceptionDetails`

#### 2. `XmlBracketedParser` (`XML_BRACKETED`)
Ingests WSO2 ESB and EthSwitch Gateway payloads containing XML structures.
- **Pattern Matcher**:
  ```java
  Pattern HEADER_PATTERN = Pattern.compile(
      "^\\[(.*?)\\]\\s+\\[(.*?)\\]\\s+\\[(.*?)\\]\\s+\\[(.*?)\\]\\s*(.*)$"
  );
  ```
- **XML Tag Extraction**:
  Extracts `<TransactionId>([^<]+)</TransactionId>`, `<SenderAccount>([^<]+)</SenderAccount>`, `<ReceiverAccount>([^<]+)</ReceiverAccount>`, `<Amount>([^<]+)</Amount>`, and `<ErrorMessage>([^<]+)</ErrorMessage>`.

#### 3. `StandardLogParser` (`STANDARD` / `STRUCTURED_TEXT`)
Ingests Temenos T24 core banking logs and general infrastructure output.
- **Pattern Matcher**:
  ```java
  Pattern STANDARD_PATTERN = Pattern.compile(
      "^(\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{3,6})?)\\s+(\\w+)\\s+\\[?(.*?)\\]?\\s+---\\s+\\[?(.*?)\\]?\\s+(.*?)\\s*:\\s*(.*)$"
  );
  ```

---

## 5. Core Algorithms & Logic

### 5.1 Multi-Hop Transaction Correlation Algorithm
Implemented in `com.nibbank.monitor.service.TransactionCorrelationService`:

```
Algorithm CorrelateTransaction(LogEntry entry):
1.  IF entry.transactionId IS NULL OR entry.transactionId IS BLANK THEN
2.      RETURN NULL (Bypass non-transactional infrastructure log)
3.  END IF
4.
5.  trace = traceRepository.findByTransactionId(entry.transactionId)
6.  IF trace NOT EXISTS THEN
7.      trace = NEW TransactionTrace(entry.transactionId, entry.channel, entry.timestamp)
8.      traceRepository.saveAndFlush(trace)
9.  END IF
10.
11. Update trace metadata: sourceAccount, phoneNumber, amount, currency if currently null
12.
13. hopOrder = DetermineHopOrder(entry.serverName):
14.     superapp  -> 1
15.     wso2      -> 2
16.     ethswitch -> 3
17.     t24       -> 4
18.
19. IF hop exists for (entry.serverName, entry.serviceName) THEN
20.     Update hop.responseTimestamp = entry.timestamp
21.     hop.latencyMs = Math.max(1, Duration(hop.requestTimestamp, hop.responseTimestamp).toMillis())
22.     IF entry.logLevel IN (ERROR, CRITICAL) THEN
23.         hop.status = "FAILED"
24.         hop.errorMessage = entry.message
25.     END IF
26. ELSE
27.     hop = NEW TransactionHop(trace, hopOrder, entry.serverName, entry.serviceName, entry.timestamp)
28.     hop.status = (entry.logLevel IN (ERROR, CRITICAL)) ? "FAILED" : "SUCCESS"
29.     trace.addHop(hop)
30. END IF
31.
32. IF entry.logLevel IN (ERROR, CRITICAL) THEN
33.     trace.status = "FAILED"
34.     trace.failureReason = entry.message
35. ELSE IF IsTerminalHop(entry.serverName) AND trace.status != "FAILED" THEN
36.     trace.status = "SUCCESS"
37. END IF
38.
39. trace.endTime = entry.timestamp
40. trace.totalLatencyMs = Math.max(15, Duration(trace.startTime, trace.endTime).toMillis())
41. RETURN traceRepository.saveAndFlush(trace)
```

### 5.2 AES-256-GCM Encryption Algorithm
Implemented in `com.nibbank.monitor.service.EncryptionService`:
- **Transformation**: `AES/GCM/NoPadding`
- **Key Spec**: 256 bits (32 bytes) derived from `nib.security.aes.master-key`.
- **Initialization Vector (IV)**: 96 bits (12 bytes) cryptographically random (`SecureRandom`) generated per encryption invocation.
- **Authentication Tag Length**: 128 bits.
- **Wire Format**: `Base64( IV [12 bytes] || CipherText [variable] || Tag [16 bytes] )`.

### 5.3 Business-Only Log Filter Specification
Implemented in `com.nibbank.monitor.controller.LogController`:

```java
Boolean filterBusinessOnly = (businessOnly != null && businessOnly) || (onlyTransactions != null && onlyTransactions);
if (filterBusinessOnly) {
    spec = spec.and((root, query, cb) -> cb.and(
        cb.isNotNull(root.get("transactionId")),
        cb.notEqual(cb.trim(root.get("transactionId")), ""),
        cb.notEqual(cb.trim(root.get("transactionId")), "N/A")
    ));
}
```
*Rationale*: Using CriteriaBuilder predicates ensures SQL translation into:
```sql
WHERE logs.transaction_id IS NOT NULL 
  AND TRIM(logs.transaction_id) != '' 
  AND TRIM(logs.transaction_id) != 'N/A'
```
This isolates financial transfers from background infrastructure noise at the database index level.

---

## 6. REST API Endpoint Reference

All endpoints (except `/api/auth/login`) require the header:
`Authorization: Bearer <JWT_TOKEN>`

### 6.1 Authentication API (`/api/auth`)

#### `POST /api/auth/login`
- **Request Body**:
  ```json
  {
    "username": "tiruwork",
    "password": "NibAdmin2026!"
  }
  ```
- **Response (200 OK)**:
  ```json
  {
    "token": "eyJhbGciOiJIUzUxMiJ9...",
    "type": "Bearer",
    "username": "tiruwork",
    "fullName": "Tiruwork",
    "roles": ["ROLE_ADMIN"],
    "permissions": ["LOGS_VIEW", "LOGS_EXPORT", "SERVERS_MANAGE", "PII_DECRYPT", "ALERTS_MANAGE", "CHAT_ACCESS"]
  }
  ```

---

### 6.2 Logs & Ingestion API (`/api/logs`)

#### `GET /api/logs`
Paginated search and filter endpoint for server telemetry.
- **Query Parameters**:
  - `page` (int, default: 0)
  - `size` (int, default: 25)
  - `serverName` (string, optional: e.g., `nib-superapp-srv01`, `ALL`)
  - `logLevel` (string, optional: `INFO`, `WARN`, `ERROR`, `CRITICAL`)
  - `isOnline` (boolean, optional: `true` for live active, `false` for past history)
  - `businessOnly` (boolean, optional: `true` to return only records with valid `transactionId`)
  - `search` (string, optional: free-text search across message, service, TxID, account, phone)
  - `sortBy` (string, default: `timestamp`)
  - `direction` (string, default: `desc`)
- **Response (200 OK)**:
  ```json
  {
    "logs": [
      {
        "id": 1085963,
        "timestamp": "2026-10-02T02:29:41",
        "logLevel": "INFO",
        "serverName": "nib-t24-core01",
        "serviceName": "CorePosting",
        "transactionId": "TX-LIVE-8693",
        "phoneNumber": "+2519****0207",
        "accountNumber": "7000****0207",
        "amount": 750.00,
        "currency": "ETB",
        "message": "TX-LIVE-8693 Account 700084380207 debited 750.00 ETB ledger updated",
        "isOnline": true
      }
    ],
    "currentPage": 0,
    "totalItems": 30,
    "totalPages": 2
  }
  ```

#### `POST /api/logs/upload`
Accepts multipart files up to 50MB.
- **Content-Type**: `multipart/form-data`
- **Form Data**:
  - `file`: Multipart binary
  - `serverName`: `nib-superapp-srv01`
  - `format`: `PIPE_DELIMITED`
- **Response (200 OK)**:
  ```json
  {
    "message": "Successfully ingested 1420 logs from 'superapp-batch.log'",
    "count": 1420,
    "server": "nib-superapp-srv01"
  }
  ```

#### `POST /api/logs/{id}/unmask`
Unmasks customer PII with mandatory justification logging.
- **Path Variable**: `id` (Long, log entry ID)
- **Request Body**:
  ```json
  {
    "justification": "Customer dispute investigation Ref #44102"
  }
  ```
- **Response (200 OK)**:
  ```json
  {
    "phoneNumber": "+251911234567",
    "unmaskedPhoneNumber": "+251911234567",
    "accountNumber": "700084380207",
    "unmaskedAccountNumber": "700084380207",
    "transactionId": "TX-LIVE-8693",
    "auditId": "14"
  }
  ```

---

### 6.3 Transaction Correlation API (`/api/transactions`)

#### `GET /api/transactions`
Returns paginated list of correlated transactions.
- **Query Parameters**: `page`, `size`, `status` (`SUCCESS`, `FAILED`, `IN_FLIGHT`), `search`.

#### `GET /api/transactions/{txId}`
Returns complete multi-hop trace including latency per hop.
- **Response (200 OK)**:
  ```json
  {
    "id": 412,
    "transactionId": "TX-NIB-66001",
    "channel": "SUPERAPP",
    "sourceAccount": "700012345678",
    "amount": 2500.00,
    "currency": "ETB",
    "status": "SUCCESS",
    "totalLatencyMs": 142,
    "hops": [
      {
        "hopOrder": 1,
        "serverName": "nib-superapp-srv01",
        "serviceName": "SuperAppChannelGateway",
        "latencyMs": 28,
        "status": "SUCCESS"
      },
      {
        "hopOrder": 2,
        "serverName": "nib-wso2-esb01",
        "serviceName": "TransferMediator",
        "latencyMs": 44,
        "status": "SUCCESS"
      },
      {
        "hopOrder": 3,
        "serverName": "nib-ethswitch-gw01",
        "serviceName": "EthSwitchClient",
        "latencyMs": 35,
        "status": "SUCCESS"
      },
      {
        "hopOrder": 4,
        "serverName": "nib-t24-core01",
        "serviceName": "CorePosting",
        "latencyMs": 35,
        "status": "SUCCESS"
      }
    ]
  }
  ```

---

### 6.4 Roles & Dynamic RBAC API (`/api/roles`)

#### `GET /api/roles`
Lists all registered roles and their permission lists.

#### `GET /api/roles/permissions`
Returns all assignable system permissions.

#### `POST /api/roles`
Creates a dynamic custom role.
- **Request Body**:
  ```json
  {
    "name": "FINANCIAL_CRIME_INVESTIGATOR",
    "description": "Specialized role for AML compliance investigators",
    "permissions": ["LOGS_VIEW", "PII_DECRYPT", "LOGS_EXPORT"]
  }
  ```
- **Response (200 OK)**:
  ```json
  {
    "id": 5,
    "name": "ROLE_FINANCIAL_CRIME_INVESTIGATOR",
    "description": "Specialized role for AML compliance investigators",
    "permissions": ["LOGS_VIEW", "PII_DECRYPT", "LOGS_EXPORT"]
  }
  ```

---

## 7. Configuration Reference (`application.yml`)

```yaml
server:
  port: 8080
  servlet:
    context-path: /

spring:
  application:
    name: nib-monitor
  servlet:
    multipart:
      enabled: true
      max-file-size: 50MB
      max-request-size: 50MB
  datasource:
    url: jdbc:mysql://localhost:3306/niB_mOnitor?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true
    username: root
    password: root
    driver-class-name: com.mysql.cj.jdbc.Driver
    hikari:
      pool-name: NibBankHikariPool
      maximum-pool-size: 15
      minimum-idle: 3
  jpa:
    open-in-view: false
    database-platform: org.hibernate.dialect.MySQLDialect
    hibernate:
      ddl-auto: update
    properties:
      hibernate:
        format_sql: true

nib:
  security:
    jwt:
      secret: 404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970
      expiration-ms: 86400000
    aes:
      master-key: 6e69622d62616e6b2d7365637572652d6b65792d323032362d61657332353621
  log:
    watcher:
      directory: ./logs/incoming
      interval-ms: 3000
```

---

## 8. Build, Packaging & Deployment Procedures

### 8.1 Prerequisites
- **Java 21 JDK**: Installed at `C:\Program Files\Java\jdk-21.0.12.1`
- **Node.js**: v18.0.0+ and npm v9+
- **Apache Maven**: 3.8+
- **MySQL**: 8.0+ running on port 3306 with schema `niB_mOnitor`

### 8.2 Build Commands (PowerShell)

```powershell
# 1. Build Frontend Production Bundle
cd c:\Users\selam\Desktop\NiBmOnitor\frontend
npm run build

# 2. Stage Frontend Artifacts into Spring Boot Static Resources
Copy-Item -Recurse -Force 'c:\Users\selam\Desktop\NiBmOnitor\frontend\dist\*' 'c:\Users\selam\Desktop\NiBmOnitor\backend\src\main\resources\static\'

# 3. Compile and Package Executable Spring Boot JAR
cd c:\Users\selam\Desktop\NiBmOnitor\backend
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
$env:PATH = 'C:\Program Files\Java\jdk-21.0.12.1\bin;' + $env:PATH
mvn clean package -DskipTests

# 4. Execute Application JAR
& "C:\Program Files\Java\jdk-21.0.12.1\bin\java.exe" -jar target\nib-monitor-1.0.0.jar
```
Application will be live and serving both REST APIs and UI at **`http://localhost:8080/`**.
