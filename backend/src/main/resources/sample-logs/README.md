# Sample log files

The demo telemetry of the development profile, as files rather than as strings inside a Java class, so it can be
read, corrected and extended without touching code: one folder per node, named exactly as the node
(`nib-superapp-srv01`, `nib-wso2-esb01`, `nib-ethswitch-gw01`, `nib-t24-core01`), holding `.log` files in that
node's own format.

| Node | Format | Files |
| :--- | :--- | :--- |
| `nib-superapp-srv01` | `PIPE_DELIMITED` | `superapp_api.log`, `superapp_api_history.log` |
| `nib-wso2-esb01` | `XML_BRACKETED` | `wso2carbon.log`, `wso2carbon_history.log` |
| `nib-ethswitch-gw01` | `XML_BRACKETED` | `ethswitch_ips.log`, `ethswitch_ips_history.log` |
| `nib-t24-core01` | `STRUCTURED_TEXT` | `t24_trans.log`, `t24_trans_history.log` |

`*_history.log` covers **24–30 September 2026**, the span to try the Logs page's date range on. The other four
files cover **1 October 2026**. Six journeys run through the history files, each one written by three or four
nodes under one transaction ID, so traces, latencies and channels all have something to show:

| Transaction | Date | Channel | Outcome |
| :--- | :--- | :--- | :--- |
| `TX-NIB-09001` | 25 Sep | SUPERAPP | Interbank transfer settled |
| `TX-NIB-09002` | 25 Sep | USSD | Wallet transfer settled |
| `TX-NIB-09003` | 26 Sep | ATM | Cash withdrawal settled (starts at the switch) |
| `TX-NIB-09004` | 27 Sep | INTERNET_BANKING | Declined by the core: insufficient funds |
| `TX-NIB-09005` | 29 Sep | AGENT_BANKING | Agent deposit settled |
| `TX-NIB-09006` | 30 Sep | MOBILE_APP | Timed out at the national switch |

A few lines belong to no transaction (heartbeats, pool and batch warnings): those are the ones that show no
channel, and they are what the *Business transactions only* switch filters away.

**How they are used.** On start-up with `nib.bootstrap.seed-sample-logs: true` (the development profile only, and
only while the `logs` table is empty) `SampleLogGeneratorService` copies every `.log` file here into the ingestion
directory under its node's folder, and they are ingested as **history** (`isOnline = false`). Nothing here is read
in production.

**Customer data is invented.** The accounts are in Nib's 7000 series and the phone numbers look Ethiopian so that
the masking, the 7000-series badge and the PII audit trail behave as they will in production, but no value belongs
to a real customer. Keep it that way: never copy a real log file into this folder.

**Adding data.** Drop a `.log` file into the right node folder, in that node's format, with a time stamp at the
start of every entry. It is picked up on the next start of a development instance with an empty `logs` table.
