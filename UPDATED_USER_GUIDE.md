# NiB Monitor — User Guide

| Property | Value |
| :--- | :--- |
| System version | 1.0.0 |
| Status | Pre-production — pending UAT sign-off |
| Audience | NOC operators, administrators, auditors, support staff |
| Installation and operations | [docs/GO_LIVE_RUNBOOK.md](docs/GO_LIVE_RUNBOOK.md), [docs/OPERATIONS.md](docs/OPERATIONS.md) |

---

## 1. What NiB Monitor does

NiB Monitor collects the logs of the payment-path servers (SuperApp gateway, WSO2 ESB, EthSwitch IPS gateway, T24 core banking), links lines that belong to the same transaction, raises alerts and helps the operations team track incidents. Customer account and phone numbers are masked everywhere; authorised staff can reveal them for a single record with a written justification, and every such access is recorded permanently.

---

## 2. Roles: what you can see and do

Your administrator assigns your role. The console shows only the pages and buttons your role allows; the server enforces the same rules.

| Page / action | Operator | Administrator | Auditor | Support |
| :--- | :---: | :---: | :---: | :---: |
| Overview, Logs, Transactions, Servers | yes | yes | yes | yes |
| Export logs to CSV | yes | yes | — | — |
| Upload logs, Ingestion page (deliveries, jobs, retry), change node status | yes | yes | — | — |
| Add / edit / delete nodes | — | yes | — | — |
| Alerts, Incidents | yes | yes | — | — |
| Unmask customer data, PII audit log | — | yes | yes | — |
| Assistant | yes | yes | — | yes |
| Users & Roles, Data retention, node ingestion profiles | — | yes | — | — |

Opening a page your role does not include (for example by a bookmark) shows **No access** with a link to your first page.

---

## 3. Signing in

1. Open the console address given by IT (HTTPS) and sign in with your username and password.
2. **First sign-in / after a password reset:** you must choose a new password before anything else. Rules: 12–128 characters, at least one upper-case letter, one lower-case letter, one digit and one symbol, and it must not contain your username. The checklist under the field shows what is still missing.
3. **Lockout:** after 5 failed attempts within 15 minutes the account is locked for 15 minutes. Wait, or ask an administrator.
4. **Session:** a session lasts up to 24 hours. Signing out, changing your password, or an administrator disabling your account ends all your sessions on every device.
5. **Change password:** your name at the bottom of the sidebar → *Change password*. **Sign out:** same menu → *Log out*.

Never share your account. Every sensitive action is recorded under your name.

---

## 4. Layout

* **Sidebar** (left; on small screens open it with the menu button), grouped into *Monitoring* (Overview, Transactions, Logs, Servers), *Operations* (Alerts, Incidents) and *Administration* (Users & Roles, PII audit log). The Alerts entry shows the number of unacknowledged alerts. The sidebar also holds *Assistant*, the light/dark theme switch, collapse, and your account menu.
* **Top bar:** page title, *Refresh data*, the alerts bell, and *Simulate live* (only on test systems where simulation is enabled).
* Data on the Overview, Logs and Servers pages refreshes automatically every few seconds while the browser tab is visible.

---

## 5. Pages

### 5.1 Overview
Headline figures (log volume by level, transactions, average latency, active alerts), trend charts for the last 24 hours, 7 days or 30 days, and infrastructure health per node. Operators and administrators can *Upload log* from here (see 5.4).

### 5.2 Logs
* **Filters:** *Mode* (All / Online / History), *Business transactions only* (entries with a transaction ID **and** a Nib 7000-series customer account; the details show a *Verified 7000-series* badge), *Server*, *Level*.
* **Search** with *Search in*:

| Search in | Use for | Example |
| :--- | :--- | :--- |
| Auto | Most searches | words such as `timeout`, or an ID such as `FT26208HRF1H` |
| Message text | Words in the message or service name; matches whole words and word beginnings (`insuff` finds "insufficient") | `insufficient funds` |
| Transaction ID | IDs that start with what you type | `FT26208` |
| Account or phone | The customer's full account number or phone number, exact match | `0911223344` or `+251911223344` |

  Searching by a customer's account or phone is recorded in the security log. Results stay masked.
* Totals above 10,000 are shown as "10,000+"; narrow the filters to see an exact count.
* Click a row for full details; click a transaction ID to open the transaction.
* **Export CSV** (Operators, Administrators) downloads `nib_monitor_logs.csv` with the current filters, up to 10,000 rows, customer data masked. A message tells you when the export was capped. Every export is recorded.

### 5.3 Transactions
Search by transaction reference (e.g. a T24 `FT…` reference — the start is enough), IPS message ID, bank code, or a customer's full account or phone number (recorded in the security log), and filter by status:
* **Success / Failed** — decided by the response codes when the logs carry them (e.g. `ACSC`, `00` = success; `RJCT`, a decline code or a reject reason = failed), otherwise by errors along the path and whether the final system (core or switch) reported;
* **In progress** — not finished yet;
* **Timed out** — nothing new arrived for 15 minutes without a final result; it returns to *In progress* if more hops arrive.

Open a transaction to see each hop (node, service, response code), its status, the time between hops, the end-to-end time, the failure or reject reason and the related log entries. Times come from the log timestamps; "—" means no time could be measured.

### 5.4 Servers and log uploads
* One card per node: status, address, format, log counts, error rate and, when the node's metrics agent is installed, CPU / memory / disk usage.
* **Set status** (Operators, Administrators): mark a node Online, Degraded or Offline. Degraded and Offline raise alerts. A node is also marked Degraded automatically when it reports a CRITICAL error now; it returns to Online after 30 quiet minutes. A status you set is never changed automatically.
* **Upload a log file** (Operators, Administrators): from a node card or Overview → *Upload log*. **Choose the node** and a `.log` or `.txt` file of up to 50 MB. The dialog shows the job: *Queued → Running (with %) → Completed*, with entries **stored**, **filtered** (framework chatter, or below the node's minimum level, removed on purpose) and **skipped** (entries that could not be read). You can close the dialog; processing continues and appears on the **Ingestion** page.
  * "Already ingested" means the same content was loaded for that node before; it is not loaded twice. A longer version of a file already loaded only adds the new part.
  * "Not ingested: not in the node's log format" means the file does not match the format registered for the node — check you chose the right node.
  * "Queue full" means many files are waiting; try again in a few minutes.
* **Add / edit / delete node** (Administrators): node names are lower-case letters, digits and hyphens and cannot be renamed later. A node that still has stored logs cannot be deleted; mark it Offline instead. The **Ingestion profile** sets how the node's files are read: log format, file-name patterns (for files dropped without a node folder), time zone of the logs, minimum level stored, expected delivery interval (for the *no telemetry* alert), channel, position in the payment path and whether it is the final system.

### 5.4a Ingestion (Operators, Administrators)
Log files reach NiB Monitor mainly as files delivered into watch folders. This page shows that path:
* **Folder watcher, workers, free disk, unattributed files** at the top.
* **Deliveries per node:** files waiting, work in progress, completed / failed / rejected in the last 24 hours, the last delivery, and a *Silent* badge when a node delivered nothing for twice its expected interval. Click a node to see its jobs.
* **Jobs:** every delivered or uploaded file, filterable by status (e.g. *Needs attention*), node (including *No node*), source, dates and file name. Open a job for its counts (stored, filtered, skipped, secrets removed, dated in the future, older errors), where it was delivered and related jobs (*same content as*, *continues*, *retry of*).
* **Retry** a failed file (it continues after what was already stored) or a rejected file whose cause was fixed. For a file that could not be attributed to a node you choose the node. Files refused for safety (links, binary content, archives…) must be delivered again correctly.

### 5.5 Alerts
Alerts come from current ERROR and CRITICAL log entries (one alert per node, service and level until it is acknowledged; errors found in older files are summarised in one *back-filled errors* alert per file) and from automatic rules: more than 5 errors on one node within a minute, transactions slower than 3.5 seconds, timed-out transactions (current ones only: transactions from older files are marked *Timed out* for review but raise no alert), nodes Degraded, Offline or silent, failed or rejected deliveries, stuck deliveries and low disk. Each alert shows which rule raised it. Filter by severity (Low, Medium, High, Critical), state and text (press Enter to apply the search).
* **Acknowledge:** you have seen it and are handling it.
* **Escalate to incident:** creates an incident linked to the alert (possible once per alert). The alert then shows a link to its incident.
* **E-mail:** sends the alert to the operations desk. The result is shown as it happened; if e-mail is disabled on this installation or the mail server refuses, you are told so.

### 5.6 Incidents
Summary of open, investigating, resolved and critical incidents; filter by status, severity, node and text. Open an incident to:
* move it *Open → Investigating → Resolved → Closed* (a resolved incident can be reopened; a closed one cannot change);
* assign it to a colleague who handles incidents, or unassign it;
* add notes (each is stamped with time and your name);
* see the related alert, transaction and log lines (customer data masked).

### 5.7 Users & Roles (Administrators)
* **Staff accounts:** create (the new user must change the temporary password at first sign-in), edit name / e-mail / department, enable or disable, assign roles, reset the password, delete (the account is deactivated and hidden; its history is kept). You cannot disable or delete your own account, and the last active administrator cannot be removed.
* **Roles:** create roles from the six permissions, edit or delete custom roles. Built-in roles cannot be deleted and the administrator role's permissions are fixed. A role still assigned to users cannot be deleted.

### 5.7a Data retention (Administrators)
How long data is kept (log entries, transactions, acknowledged alerts, archived delivered files), the cut-off dates, the schedule, the last purge and what is never purged (PII audit log, incidents, users, failed files). *Run purge now* asks you to type PURGE; deleted data cannot be restored. When retention is disabled on the installation the page says so and nothing is deleted.

### 5.8 PII audit log (Administrators, Auditors)
Every reveal of customer data: who, when, from which address, which record and the justification. Filter by operator, record ID and date range. Entries cannot be edited or deleted by anyone, including administrators.

### 5.9 Assistant
Open *Assistant* in the sidebar and use a suggested prompt or type a question. It understands requests such as:
* "trace FT26208HRF1H" — hops and timings of a transaction;
* "show server status", "show recent errors" (optionally "on nib-wso2-esb01"), "show latency", "show alerts", "show open incidents", "give me dashboard stats";
* "explain code 51", "what is RJCT", "explain reason AC04" — ISO 8583 and ISO 20022 codes.

Other questions are answered with a search of the log messages. The assistant follows fixed rules over live data; it is not an AI chatbot and does not guess. It shows only what your role may see (e.g. alerts and incidents need the alert-handling permission). Customer data in its answers is masked.

---

## 6. Revealing customer data (Administrators, Auditors)

1. Logs → find the line → *Unmask customer PII* (or the same action in the line's details).
2. Enter the business reason, at least 10 characters, e.g. the dispute or ticket number.
3. Confirm. The account, phone and names of **that one record** are shown.
4. The reveal is written to the PII audit log immediately. Reveal only what your task requires; access is reviewed.

---

## 7. Troubleshooting

| What you see | Meaning / what to do |
| :--- | :--- |
| You are returned to the sign-in page | Your session ended (expired, signed out elsewhere, password changed or account disabled). Sign in again. |
| "Too many failed login attempts" | Wait 15 minutes or contact an administrator. |
| A page or button is missing, or "No access" | Your role does not include it. Ask an administrator. |
| "You do not have permission to perform this action" | Same as above; the server refused the action. |
| Upload: "already ingested" / "queue full" | See 5.4. |
| Upload job *Failed* | Read the message on the job. Uploading the same file again continues from where it stopped. |
| Ingestion job *Rejected* | Read the reason on the job (Ingestion page). Wrong node or format: fix it and *Retry*; unsafe or unusable file: have it delivered again correctly. |
| A value shows "—" | It is unknown or could not be loaded; nothing is guessed. A notice tells you when data could not be refreshed. |
| Search finds nothing for a part of a word | Message search matches word beginnings; use the start of the word, or *Transaction ID* for IDs. |
| E-mail "not sent" | E-mail is disabled or the mail server refused; the message says which. Inform IT. |

---

## 8. Glossary

| Term | Meaning |
| :--- | :--- |
| Node | A monitored server (e.g. `nib-t24-core01`) |
| Hop | The part of a transaction handled by one node and service |
| Trace | All hops of one transaction ID |
| Entry | One log event; it can span several lines (e.g. an error with its stack trace) |
| Filtered entry | Framework chatter or an entry below the node's minimum level, removed on purpose |
| Skipped entry | An entry that could not be read or stored |
| Delivery | A log file placed in a watch folder by the node's delivery job |
| Timed out | A transaction without a final result and without news for 15 minutes |
| Masked | Shown partially, e.g. `7000****5678`, `+2519****3344` |
| Ingestion job | The processing of one uploaded or collected log file |
