package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.*;
import com.nibbank.monitor.repository.AlertEventRepository;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.repository.TransactionTraceRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ChatbotService {

    private static final Pattern TX_PATTERN = Pattern.compile("(TX-[A-Za-z0-9_-]+|TX[0-9]+)");

    private final LogEntryRepository logEntryRepository;
    private final TransactionTraceRepository traceRepository;
    private final ServerNodeRepository serverNodeRepository;
    private final AlertEventRepository alertEventRepository;
    private final com.nibbank.monitor.repository.IncidentRepository incidentRepository;

    public ChatbotService(LogEntryRepository logEntryRepository,
                          TransactionTraceRepository traceRepository,
                          ServerNodeRepository serverNodeRepository,
                          AlertEventRepository alertEventRepository,
                          com.nibbank.monitor.repository.IncidentRepository incidentRepository) {
        this.incidentRepository = incidentRepository;
        this.logEntryRepository = logEntryRepository;
        this.traceRepository = traceRepository;
        this.serverNodeRepository = serverNodeRepository;
        this.alertEventRepository = alertEventRepository;
    }

    public Map<String, Object> processQuery(String query, String username) {
        Map<String, Object> response = new HashMap<>();
        if (query == null || query.isBlank()) {
            response.put("reply", "Hello! I am your Nib Bank Log & Transaction Assistant. How can I assist you with operations today? Try typing 'help' to see what I can do.");
            response.put("type", "GREETING");
            return response;
        }

        String lower = query.toLowerCase().trim();

        // 0. Response / status / reason code explanation ("explain code 51", "what is RJCT", "ISO 91")
        boolean asksForCode = lower.contains("code") || lower.contains("explain") || lower.contains("what is")
            || lower.contains("meaning") || lower.contains("iso") || lower.contains("reason");
        if (asksForCode || query.trim().length() <= 6) {
            java.util.Optional<ResponseCodeDictionary.CodeInfo> code = ResponseCodeDictionary.findInText(query);
            if (code.isPresent()) {
                return handleCodeExplanation(code.get());
            }
        }

        // 1. Transaction Tracing Intent
        Matcher txMatcher = TX_PATTERN.matcher(query.toUpperCase());
        if (txMatcher.find() || lower.contains("trace") || lower.contains("transaction")) {
            String targetTx = txMatcher.find() ? txMatcher.group(1) : extractTxId(query);
            if (targetTx != null) {
                return handleTransactionTraceQuery(targetTx);
            }
        }

        // 2. Server Status Intent
        if (lower.contains("server") || lower.contains("node") || lower.contains("infrastructure") || lower.contains("health")) {
            return handleServerStatusQuery(lower);
        }

        // 3. Errors / Critical Log Inspection Intent
        if (lower.contains("error") || lower.contains("exception") || lower.contains("fail") || lower.contains("critical")) {
            return handleErrorsQuery(lower);
        }

        // 4a. Incident Inquiries
        if (lower.contains("incident")) {
            return handleIncidentsQuery();
        }

        // 4b. Alert Inquiries
        if (lower.contains("alert") || lower.contains("alarm")) {
            return handleAlertsQuery(lower);
        }

        // 5. System Metrics / Statistics Summary Intent
        if (lower.contains("stats") || lower.contains("metric") || lower.contains("summary") || lower.contains("overview") || lower.contains("total")) {
            return handleSummaryStatsQuery();
        }

        // 6. Help Intent
        if (lower.contains("help") || lower.contains("command") || lower.contains("what can you do")) {
            return handleHelpQuery();
        }

        // Default Fallback with Search
        return handleGenericSearch(query);
    }

    private Map<String, Object> handleTransactionTraceQuery(String txId) {
        Map<String, Object> res = new HashMap<>();
        Optional<TransactionTrace> traceOpt = traceRepository.findByTransactionId(txId);

        if (traceOpt.isEmpty()) {
            res.put("reply", String.format("No multi-hop trace records found for transaction ID **%s**. Please verify the identifier.", txId));
            res.put("type", "TRACE_NOT_FOUND");
            return res;
        }

        TransactionTrace trace = traceOpt.get();
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("### Transaction Trace: **%s**\n", trace.getTransactionId()));
        sb.append(String.format("- **Channel:** %s\n", trace.getChannel()));
        sb.append(String.format("- **Status:** %s\n", trace.getStatus().equals("SUCCESS") ? "🟢 SUCCESS" : "🔴 " + trace.getStatus()));
        sb.append(String.format("- **Total Latency:** %d ms\n", trace.getTotalLatencyMs() != null ? trace.getTotalLatencyMs() : 0));
        sb.append(String.format("- **Amount:** %s %s\n", trace.getAmount() != null ? trace.getAmount() : "N/A", trace.getCurrency()));
        sb.append(String.format("- **Source Account:** %s\n", PiiAuditService.maskAccount(trace.getSourceAccount())));
        sb.append(String.format("- **Customer Phone:** %s\n\n", PiiAuditService.maskPhone(trace.getPhoneNumber())));

        sb.append("**Multi-Hop Execution Pipeline:**\n");
        for (TransactionHop hop : trace.getHops()) {
            String icon = "SUCCESS".equalsIgnoreCase(hop.getStatus()) ? "✅" : "❌";
            sb.append(String.format("1. %s **Hop %d (%s)**: `%s` [%d ms] - Status: %s\n",
                icon, hop.getHopOrder(), hop.getServerName(), hop.getServiceName(),
                hop.getLatencyMs() != null ? hop.getLatencyMs() : 0, hop.getStatus()));
            if (hop.getErrorMessage() != null) {
                sb.append(String.format("   > ⚠️ *Error Details:* %s\n", hop.getErrorMessage()));
            }
        }

        if ("FAILED".equalsIgnoreCase(trace.getStatus()) && trace.getFailureReason() != null) {
            sb.append(String.format("\n🚨 **Failure Root Cause:** %s\n", trace.getFailureReason()));
        }

        res.put("reply", sb.toString());
        res.put("type", "TRANSACTION_TRACE");
        res.put("data", com.nibbank.monitor.controller.dto.TransactionTraceDTO.from(trace));
        return res;
    }

    private Map<String, Object> handleServerStatusQuery(String lower) {
        Map<String, Object> res = new HashMap<>();
        List<ServerNode> servers = serverNodeRepository.findAllByOrderByCreatedAtAsc();

        StringBuilder sb = new StringBuilder();
        sb.append("### Core Banking Server Nodes Status\n\n");
        sb.append("| Server Node | IP Address | Status | Format | Total Logs | Error Logs |\n");
        sb.append("| :--- | :--- | :--- | :--- | :--- | :--- |\n");

        for (ServerNode s : servers) {
            String statusBadge = "ONLINE".equalsIgnoreCase(s.getStatus()) ? "🟢 ONLINE" :
                                 ("DEGRADED".equalsIgnoreCase(s.getStatus()) ? "🟡 DEGRADED" : "🔴 OFFLINE");
            long totalLogs = s.getTotalLogCount() != null ? s.getTotalLogCount() : 0L;
            long errorLogs = s.getErrorLogCount() != null ? s.getErrorLogCount() : 0L;
            sb.append(String.format("| **%s** | `%s` | %s | %s | %,d | %,d |\n",
                s.getName(), s.getIpAddress(), statusBadge, s.getLogFormat(), totalLogs, errorLogs));
        }

        res.put("reply", sb.toString());
        res.put("type", "SERVERS_STATUS");
        res.put("data", servers);
        return res;
    }

    private Map<String, Object> handleErrorsQuery(String lower) {
        Map<String, Object> res = new HashMap<>();
        List<LogEntry> errorLogs = logEntryRepository.findTop5ByLogLevelInOrderByTimestampDesc(
            List.of(LogLevel.ERROR, LogLevel.CRITICAL)
        );

        if (errorLogs.isEmpty()) {
            res.put("reply", "Great news! No errors or critical events were found in recent log telemetry.");
            res.put("type", "NO_ERRORS");
            return res;
        }

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("### Recent System & Transaction Errors (%d latest events)\n\n", errorLogs.size()));
        for (LogEntry err : errorLogs) {
            String badge = err.getLogLevel() == LogLevel.CRITICAL ? "🚨 CRITICAL" : "⚠️ ERROR";
            sb.append(String.format("- **%s** [%s] on **%s** (`%s`):\n  %s\n",
                badge, err.getTimestamp().toString().replace("T", " "),
                err.getServerName(), err.getServiceName(), err.getMessage()));
            if (err.getExceptionDetails() != null) {
                sb.append(String.format("  > *Exception:* `%s`\n", err.getExceptionDetails()));
            }
        }

        res.put("reply", sb.toString());
        res.put("type", "ERROR_LOGS");
        res.put("data", errorLogs.stream().map(l -> com.nibbank.monitor.controller.dto.LogEntryDTO.fromEntity(l, true)).toList());
        return res;
    }

    private Map<String, Object> handleAlertsQuery(String lower) {
        Map<String, Object> res = new HashMap<>();
        List<AlertEvent> alerts = alertEventRepository.findByAcknowledgedFalseOrderByCreatedAtDesc();

        if (alerts.isEmpty()) {
            res.put("reply", "All operational alerts are currently acknowledged and resolved. No active incidents.");
            res.put("type", "NO_ALERTS");
            return res;
        }

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("### Active Operational Alerts (%d unacknowledged)\n\n", alerts.size()));
        for (AlertEvent a : alerts) {
            sb.append(String.format("- **[%s]** %s (Server: `%s`)\n  %s\n",
                a.getSeverity(), a.getTitle(), a.getServerName(), a.getDescription()));
        }

        res.put("reply", sb.toString());
        res.put("type", "ALERTS");
        res.put("data", alerts.stream().map(com.nibbank.monitor.controller.dto.AlertDTO::from).toList());
        return res;
    }

    private Map<String, Object> handleSummaryStatsQuery() {
        Map<String, Object> res = new HashMap<>();
        long totalLogs = logEntryRepository.count();
        long infoCount = logEntryRepository.countByLogLevel(LogLevel.INFO);
        long warnCount = logEntryRepository.countByLogLevel(LogLevel.WARN);
        long errorCount = logEntryRepository.countByLogLevel(LogLevel.ERROR);
        long critCount = logEntryRepository.countByLogLevel(LogLevel.CRITICAL);
        long unackAlerts = alertEventRepository.countByAcknowledgedFalse();
        Double avgLatency = traceRepository.getAverageLatencySince(LocalDateTime.now().minusHours(24));

        StringBuilder sb = new StringBuilder();
        sb.append("### Nib Bank Operations Dashboard Summary\n\n");
        sb.append(String.format("- **Total Ingested Logs:** %,d\n", totalLogs));
        sb.append(String.format("- **Information Logs:** %,d\n", infoCount));
        sb.append(String.format("- **Warnings:** %,d\n", warnCount));
        sb.append(String.format("- **Errors:** %,d\n", errorCount));
        sb.append(String.format("- **Critical Alerts:** %,d\n", critCount));
        sb.append(String.format("- **Active Unacknowledged Alerts:** %d\n", unackAlerts));
        sb.append(String.format("- **Avg 24h Transaction Latency:** %.1f ms\n", avgLatency != null ? avgLatency : 0.0));

        res.put("reply", sb.toString());
        res.put("type", "STATS_SUMMARY");
        return res;
    }

    private Map<String, Object> handleCodeExplanation(ResponseCodeDictionary.CodeInfo info) {
        Map<String, Object> res = new HashMap<>();
        res.put("reply", String.format("### %s — `%s`%n**Meaning:** %s%n%n**Suggested action:** %s",
            info.scheme(), info.code(), info.meaning(), info.action()));
        res.put("type", "CODE_EXPLANATION");
        Map<String, Object> data = new HashMap<>();
        data.put("code", info.code());
        data.put("scheme", info.scheme());
        data.put("meaning", info.meaning());
        data.put("action", info.action());
        res.put("data", data);
        return res;
    }

    private Map<String, Object> handleIncidentsQuery() {
        Map<String, Object> res = new HashMap<>();
        long open = incidentRepository.countByStatus("OPEN");
        long investigating = incidentRepository.countByStatus("INVESTIGATING");
        java.util.List<com.nibbank.monitor.entity.Incident> active = incidentRepository.findAll(
            (root, q, cb) -> root.get("status").in("OPEN", "INVESTIGATING"),
            org.springframework.data.domain.PageRequest.of(0, 5, org.springframework.data.domain.Sort.by(
                org.springframework.data.domain.Sort.Direction.DESC, "updatedAt"))).getContent();
        if (active.isEmpty()) {
            res.put("reply", "There are no open or investigating incidents right now.");
            res.put("type", "INCIDENTS");
            return res;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("### Active incidents: %d open, %d investigating%n%n", open, investigating));
        for (com.nibbank.monitor.entity.Incident i : active) {
            sb.append(String.format("- **#%d** [%s · %s] %s — %s, owner: %s%n", i.getId(), i.getSeverity(), i.getStatus(),
                i.getTitle(), i.getServerName(), i.getAssignedTo() == null ? "unassigned" : i.getAssignedTo()));
        }
        res.put("reply", sb.toString());
        res.put("type", "INCIDENTS");
        res.put("data", active.stream().map(com.nibbank.monitor.controller.dto.IncidentDTO::from).toList());
        return res;
    }

    private Map<String, Object> handleHelpQuery() {
        Map<String, Object> res = new HashMap<>();
        String help = """
            ### Nib Bank Log & Transaction Assistant
            You can ask me questions about bank operations in natural language:
            
            - **Transaction Tracing:**
              - *"Trace TX-NIB-10001"*
              - *"What happened to transaction TX-NIB-10004?"*
            - **Server Status:**
              - *"Show server status"*
              - *"Are all core banking nodes healthy?"*
            - **Errors & Incidents:**
              - *"Show recent errors"*
              - *"What are the critical failures on WSO2 ESB?"*
              - *"List unacknowledged alerts"*
            - **Telemetry & Stats:**
              - *"Show dashboard summary"*
              - *"What is the transaction latency?"*
            - **Incidents:**
              - *"Show open incidents"*
            - **Response codes (ISO 8583 / ISO 20022):**
              - *"Explain code 51"*
              - *"What is RJCT?"* or *"Explain reason AC04"*
            """;
        res.put("reply", help);
        res.put("type", "HELP");
        return res;
    }

    private Map<String, Object> handleGenericSearch(String query) {
        Map<String, Object> res = new HashMap<>();
        res.put("reply", String.format("I searched for \"%s\". Try asking specifically about a transaction ID (e.g. `trace TX-NIB-10001`), server status, or recent errors.", query));
        res.put("type", "GENERIC_SEARCH");
        return res;
    }

    private String extractTxId(String text) {
        Matcher m = TX_PATTERN.matcher(text.toUpperCase());
        if (m.find()) return m.group(1);
        return null;
    }
}
