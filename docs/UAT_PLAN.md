# User Acceptance Test Plan — NiB Monitor 1.0.0

Audience: UAT testers from operations, administration, compliance and customer support, and the UAT coordinator.
Goal: confirm that use cases UC-01 to UC-06 ([../RAD.md](../RAD.md) §5) work for each role on a production-like system, and that each role is refused what it must not do.

The same use cases run automatically on every build (`backend/src/test/java/.../acceptance/UseCaseAcceptanceTest.java`, API level, one test per use case with the RAD personas). That is the regression baseline; this manual UAT in the real UI with bank staff is the formal acceptance.

---

## 1. Set-up

### 1.1 Environment
* UAT server installed per [GO_LIVE_RUNBOOK.md](GO_LIVE_RUNBOOK.md) with `SPRING_PROFILES_ACTIVE=prod`, simulation disabled, e-mail pointed at a test mailbox (or disabled — then expect the "disabled" message in UC-04).
* Browsers: current Chrome or Edge, and Firefox.
* **No real customer data in UAT** unless compliance approves it in writing.

### 1.2 Accounts
The UAT administrator creates one named account per tester. Passwords are handed over by the administrator, never written in this document; every tester changes the temporary password at first sign-in.

| Persona | Role | Tester |
| :--- | :--- | :--- |
| O — Operator | `ROLE_OPERATOR` | |
| A — Administrator | `ROLE_ADMIN` | |
| U — Auditor | `ROLE_AUDITOR` | |
| S — Support | `ROLE_SUPPORT` | |

### 1.3 Test data
The UAT log set: four files with **synthetic** customer data, supplied by the development team (the development sample generator's output). Each file belongs to the node in the table: choose that node when uploading, or place it in the node's sub-folder of the watch folder. Never use real production logs for UAT.

| File | Node | Contains |
| :--- | :--- | :--- |
| `superapp_api.log` | `nib-superapp-srv01` | TX-NIB-10001…10004 at the gateway, a heartbeat, a rate-limit warning, an ERROR for TX-NIB-10004 |
| `wso2carbon.log` | `nib-wso2-esb01` | mediation of all four; ERROR for TX-NIB-10003 (response code 51); CRITICAL timeout for TX-NIB-10004 (code 96) |
| `ethswitch_ips.log` | `nib-ethswitch-gw01` | TX-NIB-10001 authorised (00); CRITICAL link drop for TX-NIB-10004 |
| `t24_trans.log` | `nib-t24-core01` | postings for 10001, 10002; ERROR "insufficient available balance" for 10003 |

Expected transactions after loading:

| Transaction | Expected status | Notes |
| :--- | :--- | :--- |
| TX-NIB-10001 | Success | 4 hops (SuperApp → WSO2 → EthSwitch → T24), total about 450 ms |
| TX-NIB-10002 | Success | Airtime top-up via WSO2 → T24 |
| TX-NIB-10003 | Failed | Insufficient funds (code 51) |
| TX-NIB-10004 | Failed | EthSwitch timeout (code 96); CRITICAL alerts |

### 1.4 Recording results
For each step mark **P** (pass) or **F** (fail). For a failure, note the defect ID, take a screenshot that shows **no unmasked customer data**, and continue where possible.

---

## 2. Administrator preparation (persona A)

| # | Step | Expected | P/F |
| :--- | :--- | :--- | :---: |
| A-1 | Sign in with the temporary password | Forced to set a new password; the checklist shows the rules (12+ characters, upper, lower, digit, symbol, not the username) | |
| A-2 | Try a weak password (`password123`) | Refused with the missing rules listed | |
| A-3 | Set a valid password | Console opens on Overview; sidebar shows Monitoring, Operations and Administration | |
| A-4 | Users & Roles → create the O, U and S accounts with their roles | Accounts listed with role badges | |
| A-5 | Servers: check the four nodes exist with the formats in RAD §1.3; open each node's *Ingestion profile* | Formats as listed; file-name patterns `*superapp*`, `*wso2*`, `*ethswitch*`, `*t24*`; T24 and EthSwitch marked as final hop | |
| A-6 | Servers → add a node `nib-uat-test01` (UAT, OTHER, *Structured text (T24 core)*, 10.0.0.10, expected delivery interval 60) | Node card appears; IT confirms the folder `incoming/nib-uat-test01/` was created | |
| A-7 | Edit its display name; then delete it | Saved; deleted | |
| A-8 | Try to add a node named `Bad Name!`, or without choosing a log format | Refused with a validation message | |
| A-9 | Administration → *Data retention* | Policy, cut-off dates, schedule, "never purged" list; if retention is disabled on UAT the page says so and *Run purge now* is unavailable | |

---

## 3. Use-case walkthroughs

### UC-03 Log file ingestion (persona O) — run first, it loads the data

| # | Step | Expected | P/F |
| :--- | :--- | :--- | :---: |
| 3-1 | Overview → *Upload log* → node *nib-superapp-srv01* → `superapp_api.log` → upload | Dialog shows job #, Queued → Running → Completed; counts *stored* > 0, *filtered* and *skipped* shown | |
| 3-2 | Repeat for the other three files, choosing each file's node | All jobs Completed. Uploading without choosing a node is not possible | |
| 3-3 | Upload `superapp_api.log` again | "Already ingested … job #…"; nothing is stored twice | |
| 3-4 | Upload a `.pdf` or `.exe` file | Refused: only .log and .txt | |
| 3-5 | Upload `wso2carbon.log` for node *nib-t24-core01* (wrong node) | Job *Rejected*: "not in the node's log format"; nothing stored | |
| 3-6 | Upload a file and close the dialog immediately | Toast says processing continues; *Ingestion* page shows it Completed | |
| 3-7 | (IT assists) copy a new small log file into `incoming/<node>/` using a `.part` name, then rename it | Not touched while named `.part`; after the rename it is processed within seconds, moved to `processed/<node>/`, and listed as a folder delivery on the *Ingestion* page | |
| 3-8 | (IT assists) drop `gateway-test.log` (matching no node's pattern) directly into `incoming/` | Job *Rejected* "No node could be determined", file in `rejected/_unrouted/`, a *File rejected* alert; *Retry* asks for the node — choose *nib-superapp-srv01* → new job Completed | |
| 3-9 | (IT assists) deliver the file of 3-7 again under another name | Job *Duplicate* ("same content as #…"); nothing stored twice | |
| 3-10 | *Ingestion* page → *Deliveries per node*; filter jobs by *Needs attention* | Every node with waiting files, 24 h outcomes and last delivery; only failed / rejected jobs listed | |
| 3-11 | Overview | KPI cards and charts show the loaded data | |

### UC-01 End-to-end transaction triage (persona O, then S)

| # | Step | Expected | P/F |
| :--- | :--- | :--- | :---: |
| 1-1 | Logs → *Search in: Transaction ID* → `TX-NIB-10003` | Only lines of TX-NIB-10003 (from several nodes) | |
| 1-2 | Check the customer columns | Account shown as `7000****3322`, phone as `+2519****5566` | |
| 1-3 | Click the transaction ID | Transaction dialog: status Failed, failure reason mentions insufficient funds, hops in time order with per-hop latency | |
| 1-4 | Transactions → search `TX-NIB-10001` → open | Success, 4 hops, end-to-end time ≈ 450 ms | |
| 1-5 | Logs → *Search in: Auto* → `timeout` | Lines with a word starting with "timeout", e.g. "Downstream gateway timeout reported…" for TX-NIB-10004 (word search: "timed out" is a different word) | |
| 1-6 | Logs → *Business transactions only* on; Level = ERROR | Only ERROR entries that carry a transaction ID and a 7000-series customer account (badge *Verified 7000-series* in the details) | |
| 1-7 | Logs → Server = nib-t24-core01, Mode = Online | Only T24 lines | |
| 1-8 | Repeat 1-1 and 1-3 as persona S | Same results, all customer data masked; no Unmask action, no Export button | |

### UC-02 Audited PII unmasking (persona U, then A)

| # | Step | Expected | P/F |
| :--- | :--- | :--- | :---: |
| 2-1 | Logs → find the TX-NIB-10003 line from the SuperApp → *Unmask customer PII* | Dialog asks for a business justification | |
| 2-2 | Enter `test` (4 characters) | Confirm stays disabled / refused: at least 10 characters | |
| 2-3 | Enter `UAT dispute ticket UAT-0001` and confirm | Full account `700055443322` and phone shown for this record only | |
| 2-4 | Close and reopen the line | Data masked again | |
| 2-5 | PII audit log page | New entry: your username, time, client IP (the workstation or proxy address, not 127.0.0.1), record ID, justification | |
| 2-6 | Filter the audit log by your username and today's date | Entry found; filter by another operator → not shown | |
| 2-7 | As persona A, repeat 2-3 for another record | Allowed; audited under A's name | |
| 2-8 | Ask IT/DBA to try `UPDATE pii_audit_logs …` as the application account on UAT | Rejected by the database ("append-only") | |

### UC-04 Alert triage, acknowledgement and escalation (persona O)

| # | Step | Expected | P/F |
| :--- | :--- | :--- | :---: |
| 4-1 | Sidebar shows a number on Alerts | Count of unacknowledged alerts | |
| 4-2 | Alerts → filter severity CRITICAL, then HIGH | CRITICAL: the TX-NIB-10004 CRITICAL lines. HIGH: the ERROR lines and, within about a minute, one node-status alert per node turned DEGRADED by a CRITICAL line (WSO2, EthSwitch) | |
| 4-3 | Open an alert's description | No full account or phone number | |
| 4-4 | *Acknowledge* an alert | Shows "Acknowledged by <you>"; badge count decreases | |
| 4-5 | *Escalate to incident* on a CRITICAL alert | Incident created; the alert shows "Escalated · INC #n" with a link; escalate is no longer offered | |
| 4-6 | *E-mail* an alert | Test mailbox receives it with masked data, or the console states e-mail is disabled — never a false "sent" | |
| 4-7 | Incidents → open the incident | Related alert, transaction and log lines shown (masked) | |
| 4-8 | Assign to another operator; add a note | Owner shown; note stamped with time and your name | |
| 4-9 | Status → Investigating → Resolved | Resolved by you, with time | |
| 4-10 | Reopen (→ Open), then Resolved → Closed | Allowed; after Closed no status, note or assignment change is possible | |
| 4-11 | Servers → set nib-t24-core01 to OFFLINE; wait 1–2 minutes | A CRITICAL node-status alert appears once (not repeated every minute) | |
| 4-12 | Set the node back to ONLINE | — | |

### UC-05 Assistant queries (persona O, then S)

| # | Step | Expected | P/F |
| :--- | :--- | :--- | :---: |
| 5-1 | Sidebar → Assistant → "Show server status" | List of nodes and their status | |
| 5-2 | "trace TX-NIB-10001" | Hops and timings; customer data masked | |
| 5-3 | "explain code 51" | Insufficient funds (ISO 8583) | |
| 5-4 | "what is RJCT" | ISO 20022 rejected status | |
| 5-5 | "explain code 77" | Not explained (the assistant does not invent meanings) | |
| 5-6 | "show open incidents", "give me dashboard stats", "help" | Corresponding answers | |
| 5-7 | Repeat 5-1 and 5-2 as persona S | Works | |
| 5-8 | As persona S: "show open incidents", "show alerts" | The assistant says the alert-handling permission is needed; no alert or incident data is shown | |

### UC-06 Log export (persona O)

| # | Step | Expected | P/F |
| :--- | :--- | :--- | :---: |
| 6-1 | Logs → Level ERROR → *Export CSV* | `nib_monitor_logs.csv` downloads | |
| 6-2 | Open in Excel | Columns: Timestamp, Level, Source, Service, Transaction ID, Customer Info (PII), Status, Message; non-Latin text correct; only ERROR lines | |
| 6-3 | Inspect customer columns and messages | Masked; no full account or phone number anywhere in the file | |
| 6-4 | IT checks `security-audit.log` | `LOGS_EXPORTED` entry with your username and the filters | |

---

## 4. Access control and negative checks

| # | Persona | Step | Expected | P/F |
| :--- | :--- | :--- | :--- | :---: |
| N-1 | S | Sidebar | Overview, Transactions, Logs, Servers only (no Alerts, Incidents, Ingestion, Users, PII audit log, Data retention) | |
| N-2 | S | Type `/users`, `/audit`, `/incidents`, `/ingestion`, `/retention` in the address bar | "No access" page naming the page, with a link back; no data of that page is loaded | |
| N-3 | S | Servers page | No upload, status change, add/edit/delete | |
| N-4 | U | Sidebar | Overview, Transactions, Logs, Servers, PII audit log; no Alerts, Incidents, Users; no Assistant | |
| N-5 | U | Logs | Unmask available; no Export button | |
| N-6 | O | Sidebar | Ingestion present; no Users & Roles, no PII audit log, no Data retention; no Unmask action | |
| N-7 | O | Servers | Upload and status change available; add/edit/delete node not available | |
| N-8 | A | Users & Roles → disable own account / delete own account | Refused | |
| N-9 | A | Disable persona S while S is signed in | S is signed out on the next action | |
| N-10 | A | Reset S's password | S must set a new password at next sign-in | |
| N-11 | any | Enter a wrong password 5 times | Account locked for 15 minutes with a clear message | |
| N-12 | any | Sign out; press Back in the browser | Sign-in page; no data shown | |
| N-13 | any | Change own password while signed in on a second browser | The second browser is signed out | |
| N-14 | A | Users & Roles → delete a built-in role | Refused | |
| N-15 | A | Create a custom role with LOGS_VIEW only, assign to a test user | That user sees only the read-only pages | |

---

## 5. Non-functional checks

| # | Check | Expected | P/F |
| :--- | :--- | :--- | :---: |
| F-1 | Load test report (`IngestionLoadTest`, 1,000,000 lines) on the UAT database, attached by IT | Completed; listed paged queries p95 ≤ 250 ms (reference run on a laptop MySQL: 6–36 ms, see README) | |
| F-2 | Logs page with the load-test data: change filters and pages | Responds within about a second; totals above 10,000 shown as "10,000+" | |
| F-3 | Chrome/Edge and Firefox: sign in, Logs, Transactions, Incidents | Same behaviour | |
| F-4 | Phone-width browser window | Sidebar opens as a drawer; pages usable | |
| F-5 | Dark theme toggle | Readable in both themes | |
| F-6 | IT restarts the service during an upload of a large file | Job resumes after the restart and completes; no duplicate lines | |

---

## 6. Sign-off

| Persona | Scenarios | Result (all P / open defects) | Tester | Date | Signature |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Administrator | §2, UC-02, N-8–N-10, N-14, N-15 | | | | |
| Operator | UC-03, UC-01, UC-04, UC-05, UC-06, N-6, N-7 | | | | |
| Auditor | UC-02, N-4, N-5 | | | | |
| Support | UC-01, UC-05, N-1–N-3 | | | | |
| Non-functional | §5 | | | | |

| Open defects accepted for go-live | Severity | Accepted by | Date |
| :--- | :--- | :--- | :--- |
| | | | |

**UAT decision:** [ ] Accepted  [ ] Accepted with listed defects  [ ] Rejected

| Business owner | Name | Date | Signature |
| :--- | :--- | :--- | :--- |
| | | | |
