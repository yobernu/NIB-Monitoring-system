package com.nibbank.monitor.service;

import com.nibbank.monitor.controller.dto.AlertDTO;
import com.nibbank.monitor.controller.dto.IncidentDTO;
import com.nibbank.monitor.controller.dto.LogEntryDTO;
import com.nibbank.monitor.controller.dto.TransactionTraceDTO;
import com.nibbank.monitor.entity.*;
import com.nibbank.monitor.persistence.LogSearch;
import com.nibbank.monitor.repository.AlertEventRepository;
import com.nibbank.monitor.repository.IncidentRepository;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.repository.TransactionTraceRepository;
import com.nibbank.monitor.util.PiiMasker;
import com.nibbank.monitor.util.TransactionRefs;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Rule-based operations assistant (FR-8.2). It is not AI: each question is matched against a fixed set of
 * intents and answered from stored telemetry.
 * <p>
 * Every intent requires the same permission as the API it summarises (traces, logs, nodes and statistics:
 * LOGS_VIEW; alerts and incidents: ALERTS_MANAGE). A caller without it gets a NOT_PERMITTED reply, never the
 * data. Code explanations are reference data and need only CHAT_ACCESS (checked by the controller).
 * Replies are PII-masked here and again by the controller.
 */
@Service
@Transactional(readOnly = true)
public class ChatbotService {

    static final String LOGS_VIEW = "LOGS_VIEW";
    static final String ALERTS_MANAGE = "ALERTS_MANAGE";
    private static final int MAX_RESULTS = 5;

    /** Filler words removed before a free-text question is turned into a full-text search. */
    private static final Set<String> FILLER = Set.of(
        "a", "an", "and", "any", "anything", "are", "about", "all", "can", "could", "details", "did", "do", "does",
        "everything", "find", "for", "from", "get", "give", "going", "happen", "happened", "happening", "have", "how",
        "i", "in", "info", "information", "is", "it", "last", "latest", "list", "log", "logs", "lines", "line", "look",
        "me", "mentioning", "my", "new", "newest", "of", "on", "or", "please", "recent", "regarding", "related", "search",
        "see", "show", "some", "something", "tell", "that", "the", "there", "this", "to", "today", "was", "we", "were",
        "what", "when", "where", "which", "who", "why", "with", "yesterday", "you");

    private final LogEntryRepository logEntryRepository;
    private final TransactionTraceRepository traceRepository;
    private final ServerNodeRepository serverNodeRepository;
    private final AlertEventRepository alertEventRepository;
    private final IncidentRepository incidentRepository;
    private final TelemetryStatsService statsService;

    public ChatbotService(LogEntryRepository logEntryRepository,
                          TransactionTraceRepository traceRepository,
                          ServerNodeRepository serverNodeRepository,
                          AlertEventRepository alertEventRepository,
                          IncidentRepository incidentRepository,
                          TelemetryStatsService statsService) {
        this.logEntryRepository = logEntryRepository;
        this.traceRepository = traceRepository;
        this.serverNodeRepository = serverNodeRepository;
        this.alertEventRepository = alertEventRepository;
        this.incidentRepository = incidentRepository;
        this.statsService = statsService;
    }

    /**
     * @param authorities the caller's granted authorities (permissions and roles)
     */
    public Map<String, Object> processQuery(String query, Set<String> authorities) {
        if (query == null || query.isBlank()) {
            return reply("GREETING", "Hello! I am the NiB Monitor operations assistant. Type **help** to see what I can answer for your role.");
        }
        String lower = query.toLowerCase(Locale.ROOT).trim();

        // 1. Response / status / reason codes (reference data)
        boolean asksForCode = lower.contains("code") || lower.contains("explain") || lower.contains("what is")
            || lower.contains("meaning") || lower.contains("iso") || lower.contains("reason");
        if (asksForCode || query.trim().length() <= 6) {
            Optional<ResponseCodeDictionary.CodeInfo> code = ResponseCodeDictionary.findInText(query);
            if (code.isPresent()) {
                return codeExplanation(code.get());
            }
        }

        // 2. Help
        if (lower.contains("help") || lower.contains("what can you do") || lower.contains("command")) {
            return help(authorities);
        }

        // 3. A specific transaction
        Optional<String> reference = TransactionRefs.findInUserText(query);
        if (reference.isPresent()) {
            return requires(authorities, LOGS_VIEW, "transaction traces", () -> transactionTrace(reference.get()));
        }

        // 4. Latency
        if (lower.contains("latency") || lower.contains("slow")) {
            return requires(authorities, LOGS_VIEW, "transaction latency", this::latency);
        }

        // 5. Alerts and incidents
        if (lower.contains("incident")) {
            return requires(authorities, ALERTS_MANAGE, "incidents", this::incidents);
        }
        if (lower.contains("alert") || lower.contains("alarm")) {
            return requires(authorities, ALERTS_MANAGE, "alerts", this::alerts);
        }

        // 6. Errors (optionally for one node)
        if (lower.contains("error") || lower.contains("exception") || lower.contains("fail") || lower.contains("critical")) {
            return requires(authorities, LOGS_VIEW, "log lines", () -> errors(lower));
        }

        // 7. Nodes
        if (lower.contains("server") || lower.contains("node") || lower.contains("infrastructure") || lower.contains("health")) {
            return requires(authorities, LOGS_VIEW, "node status", this::nodeStatus);
        }

        // 8. Statistics
        if (lower.contains("stats") || lower.contains("statistic") || lower.contains("metric") || lower.contains("summary")
            || lower.contains("overview") || lower.contains("total") || lower.contains("dashboard")) {
            return requires(authorities, LOGS_VIEW, "statistics", this::statistics);
        }

        // 9. Anything else: a real full-text search over log messages
        return requires(authorities, LOGS_VIEW, "log search", () -> search(query));
    }

    // ------------------------------------------------------------------ intents

    private Map<String, Object> transactionTrace(String reference) {
        Optional<TransactionTrace> traceOpt = traceRepository.findByTransactionId(reference);
        if (traceOpt.isEmpty()) {
            return reply("TRACE_NOT_FOUND", String.format("No trace was found for transaction **%s**. Check the reference "
                + "(T24 FT references look like FT26208HRF1H).", reference));
        }
        TransactionTrace trace = traceOpt.get();
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("### Transaction **%s**%n", trace.getTransactionId()));
        sb.append(String.format("- **Status:** %s%n", trace.getStatus()));
        if (trace.getChannel() != null) {
            sb.append(String.format("- **Channel:** %s%n", trace.getChannel()));
        }
        if (trace.getTotalLatencyMs() != null) {
            sb.append(String.format("- **End-to-end latency:** %,d ms%n", trace.getTotalLatencyMs()));
        }
        if (trace.getAmount() != null) {
            sb.append(String.format("- **Amount:** %s %s%n", trace.getAmount().toPlainString(),
                trace.getCurrency() == null ? "" : trace.getCurrency()));
        }
        if (trace.getSourceAccount() != null) {
            sb.append(String.format("- **Source account:** %s%n", PiiMasker.maskAccount(trace.getSourceAccount())));
        }
        if (trace.getPhoneNumber() != null) {
            sb.append(String.format("- **Customer phone:** %s%n", PiiMasker.maskPhone(trace.getPhoneNumber())));
        }
        List<TransactionHop> hops = new ArrayList<>(trace.getHops());
        hops.sort(Comparator.comparing(TransactionHop::getRequestTimestamp, Comparator.nullsLast(Comparator.naturalOrder())));
        sb.append(String.format("%n**Hops (%d):**%n", hops.size()));
        int n = 1;
        for (TransactionHop hop : hops) {
            sb.append(String.format("%d. **%s** · `%s` · %s%s%n", n++, hop.getServerName(), hop.getServiceName(), hop.getStatus(),
                hop.getLatencyMs() == null ? "" : String.format(" · %,d ms", hop.getLatencyMs())));
            if (hop.getErrorMessage() != null) {
                sb.append(String.format("   > %s%n", hop.getErrorMessage()));
            }
        }
        if ("FAILED".equalsIgnoreCase(trace.getStatus()) && trace.getFailureReason() != null) {
            sb.append(String.format("%n**Failure reason:** %s%n", trace.getFailureReason()));
        }
        Map<String, Object> res = reply("TRANSACTION_TRACE", sb.toString());
        res.put("data", TransactionTraceDTO.from(trace));
        return res;
    }

    private Map<String, Object> latency() {
        Map<String, Object> stats = statsService.transactionStats();
        List<TransactionTrace> slowest = traceRepository.findTop5ByStartTimeGreaterThanEqualAndTotalLatencyMsNotNullOrderByTotalLatencyMsDesc(
            LocalDateTime.now().minusHours(24));
        StringBuilder sb = new StringBuilder("### Transaction latency (last 24 hours)\n\n");
        Object avg = stats.get("averageLatencyMs");
        sb.append(avg == null ? "- **Average end-to-end latency:** no measured transactions\n"
            : String.format("- **Average end-to-end latency:** %s ms%n", avg));
        if (slowest.isEmpty()) {
            sb.append("- No transactions with a measured latency in the last 24 hours.\n");
        } else {
            sb.append("\n**Slowest transactions:**\n");
            for (TransactionTrace t : slowest) {
                sb.append(String.format("- **%s** · %,d ms · %s%n", t.getTransactionId(), t.getTotalLatencyMs(), t.getStatus()));
            }
        }
        Map<String, Object> res = reply("LATENCY", sb.toString());
        res.put("data", slowest.stream().map(TransactionTraceDTO::from).toList());
        return res;
    }

    private Map<String, Object> errors(String lower) {
        Optional<ServerNode> node = mentionedNode(lower);
        List<LogLevel> levels = List.of(LogLevel.ERROR, LogLevel.CRITICAL);
        List<LogEntry> errors = node.isPresent()
            ? logEntryRepository.findTop5ByServerNameAndLogLevelInOrderByTimestampDesc(node.get().getName(), levels)
            : logEntryRepository.findTop5ByLogLevelInOrderByTimestampDesc(levels);
        String scope = node.map(n -> " on **" + n.getName() + "**").orElse("");
        if (errors.isEmpty()) {
            return reply("NO_ERRORS", "No ERROR or CRITICAL log lines are stored" + scope + ".");
        }
        StringBuilder sb = new StringBuilder(String.format("### Latest %d error lines%s%n%n", errors.size(), scope));
        for (LogEntry e : errors) {
            sb.append(String.format("- **%s** %s · **%s** · `%s`%n  %s%n", e.getLogLevel(), e.getTimestamp().toString().replace('T', ' '),
                e.getServerName(), e.getServiceName(), e.getMessage()));
            if (e.getExceptionDetails() != null) {
                sb.append(String.format("  > %s%n", e.getExceptionDetails()));
            }
        }
        Map<String, Object> res = reply("ERROR_LOGS", sb.toString());
        res.put("data", errors.stream().map(l -> LogEntryDTO.fromEntity(l, true)).toList());
        return res;
    }

    private Map<String, Object> alerts() {
        List<AlertEvent> alerts = alertEventRepository.findByAcknowledgedFalseOrderByCreatedAtDesc();
        if (alerts.isEmpty()) {
            return reply("NO_ALERTS", "There are no unacknowledged alerts.");
        }
        StringBuilder sb = new StringBuilder(String.format("### Unacknowledged alerts: %d%n%n", alerts.size()));
        for (AlertEvent a : alerts.subList(0, Math.min(alerts.size(), 10))) {
            sb.append(String.format("- **[%s]** %s (node `%s`)%n", a.getSeverity(), a.getTitle(), a.getServerName()));
        }
        if (alerts.size() > 10) {
            sb.append(String.format("%n…and %d more on the Alerts page.%n", alerts.size() - 10));
        }
        Map<String, Object> res = reply("ALERTS", sb.toString());
        res.put("data", alerts.stream().limit(10).map(AlertDTO::from).toList());
        return res;
    }

    private Map<String, Object> incidents() {
        long open = incidentRepository.countByStatus("OPEN");
        long investigating = incidentRepository.countByStatus("INVESTIGATING");
        List<Incident> active = incidentRepository.findAll(
            (root, q, cb) -> root.get("status").in("OPEN", "INVESTIGATING"),
            PageRequest.of(0, MAX_RESULTS, Sort.by(Sort.Direction.DESC, "updatedAt"))).getContent();
        if (active.isEmpty()) {
            return reply("INCIDENTS", "There are no open or investigating incidents.");
        }
        StringBuilder sb = new StringBuilder(String.format("### Active incidents: %d open, %d investigating%n%n", open, investigating));
        for (Incident i : active) {
            sb.append(String.format("- **#%d** [%s · %s] %s — %s, owner: %s%n", i.getId(), i.getSeverity(), i.getStatus(),
                i.getTitle(), i.getServerName(), i.getAssignedTo() == null ? "unassigned" : i.getAssignedTo()));
        }
        Map<String, Object> res = reply("INCIDENTS", sb.toString());
        res.put("data", active.stream().map(IncidentDTO::from).toList());
        return res;
    }

    private Map<String, Object> nodeStatus() {
        List<ServerNode> nodes = serverNodeRepository.findAllByOrderByCreatedAtAsc();
        StringBuilder sb = new StringBuilder("### Monitored nodes\n\n| Node | Status | Log format | Stored lines | Error lines |\n| :--- | :--- | :--- | ---: | ---: |\n");
        for (ServerNode s : nodes) {
            sb.append(String.format("| **%s** | %s | %s | %,d | %,d |%n", s.getName(), s.getStatus(), s.getLogFormat(),
                s.getTotalLogCount() == null ? 0 : s.getTotalLogCount(), s.getErrorLogCount() == null ? 0 : s.getErrorLogCount()));
        }
        Map<String, Object> res = reply("SERVERS_STATUS", sb.toString());
        res.put("data", nodes);
        return res;
    }

    private Map<String, Object> statistics() {
        Map<String, Object> logs = statsService.logStats();
        Map<String, Object> tx = statsService.transactionStats();
        String text = String.format("""
            ### Monitoring summary
            - **Stored log lines:** %,d (INFO %,d · WARN %,d · ERROR %,d · CRITICAL %,d)
            - **Unacknowledged alerts:** %,d
            - **Transactions:** %,d (success %,d · failed %,d · in progress %,d · timed out %,d)
            - **Average latency (24 h):** %s
            """,
            (Long) logs.get("totalLogs"), (Long) logs.get("infoCount"), (Long) logs.get("warnCount"),
            (Long) logs.get("errorCount"), (Long) logs.get("criticalCount"), (Long) logs.get("activeAlerts"),
            (Long) tx.get("totalTransactions"), (Long) tx.get("successCount"), (Long) tx.get("failedCount"),
            (Long) tx.get("inProgressCount"), (Long) tx.get("timedOutCount"),
            tx.get("averageLatencyMs") == null ? "no measured transactions" : tx.get("averageLatencyMs") + " ms");
        Map<String, Object> res = reply("STATS_SUMMARY", text);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("logs", logs);
        data.put("transactions", tx);
        res.put("data", data);
        return res;
    }

    private Map<String, Object> search(String query) {
        StringBuilder words = new StringBuilder();
        for (String w : query.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}_]+")) {
            if (!w.isBlank() && !FILLER.contains(w)) {
                words.append(w).append(' ');
            }
        }
        LogSearch.Plan plan = LogSearch.plan(words.toString().trim().isEmpty() ? "-" : words.toString(), LogSearch.Scope.TEXT);
        if (plan.mode() != LogSearch.Mode.FULL_TEXT) {
            Map<String, Object> res = help(Set.of(LOGS_VIEW));
            res.put("reply", "I did not understand the question. " + res.get("reply"));
            return res;
        }
        List<LogEntry> hits = logEntryRepository.findPageCapped(LogSearch.toSpecification(plan),
            PageRequest.of(0, MAX_RESULTS, Sort.by(Sort.Direction.DESC, "timestamp")), MAX_RESULTS).content();
        String terms = plan.booleanQuery().replace("+", "").replace("*", "");
        if (hits.isEmpty()) {
            return reply("SEARCH_RESULTS", String.format("No stored log lines contain all of: **%s**. Type **help** for the questions I can answer.", terms));
        }
        StringBuilder sb = new StringBuilder(String.format("### Newest log lines matching: %s%n%n", terms));
        for (LogEntry e : hits) {
            sb.append(String.format("- %s · **%s** · %s · %s%n", e.getTimestamp().toString().replace('T', ' '), e.getServerName(),
                e.getLogLevel(), e.getMessage()));
        }
        Map<String, Object> res = reply("SEARCH_RESULTS", sb.toString());
        res.put("data", hits.stream().map(l -> LogEntryDTO.fromEntity(l, true)).toList());
        return res;
    }

    private Map<String, Object> codeExplanation(ResponseCodeDictionary.CodeInfo info) {
        Map<String, Object> res = reply("CODE_EXPLANATION", String.format("### %s — `%s`%n**Meaning:** %s%n%n**Suggested action:** %s",
            info.scheme(), info.code(), info.meaning(), info.action()));
        Map<String, Object> data = new HashMap<>();
        data.put("code", info.code());
        data.put("scheme", info.scheme());
        data.put("meaning", info.meaning());
        data.put("action", info.action());
        res.put("data", data);
        return res;
    }

    private Map<String, Object> help(Set<String> authorities) {
        StringBuilder sb = new StringBuilder("### What I can answer for your role\n");
        if (authorities.contains(LOGS_VIEW)) {
            sb.append("""
                - **A transaction:** *"Trace FT26208HRF1H"*, *"What happened to TX-NIB-10004?"*
                - **Latency:** *"What is the transaction latency?"*
                - **Errors:** *"Show recent errors"*, *"Errors on nib-wso2-esb01"*
                - **Nodes:** *"Show server status"*
                - **Summary:** *"Show the dashboard summary"*
                - **Search:** any other words are searched in the stored log messages
                """);
        }
        if (authorities.contains(ALERTS_MANAGE)) {
            sb.append("""
                - **Alerts:** *"List unacknowledged alerts"*
                - **Incidents:** *"Show open incidents"*
                """);
        }
        sb.append("""
            - **Response codes (ISO 8583 / ISO 20022):** *"Explain code 51"*, *"What is RJCT?"*, *"Explain reason AC04"*
            """);
        return reply("HELP", sb.toString());
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> requires(Set<String> authorities, String permission, String subject,
                                         java.util.function.Supplier<Map<String, Object>> answer) {
        if (!authorities.contains(permission)) {
            Map<String, Object> res = reply("NOT_PERMITTED", String.format(
                "Your role does not include access to %s (%s). Ask an administrator if you need it.", subject, permission));
            res.put("requiredPermission", permission);
            return res;
        }
        return answer.get();
    }

    /** A registered node named in the question, by full name or by a distinctive part of it (e.g. "wso2"). */
    private Optional<ServerNode> mentionedNode(String lower) {
        for (ServerNode node : serverNodeRepository.findAllByOrderByCreatedAtAsc()) {
            String name = node.getName().toLowerCase(Locale.ROOT);
            if (lower.contains(name)) {
                return Optional.of(node);
            }
            for (String part : name.split("-")) {
                if (part.length() >= 3 && !part.equals("nib") && part.chars().anyMatch(Character::isLetter)
                    && lower.matches(".*\\b" + java.util.regex.Pattern.quote(part) + "\\b.*")) {
                    return Optional.of(node);
                }
            }
        }
        return Optional.empty();
    }

    private static Map<String, Object> reply(String type, String text) {
        Map<String, Object> res = new HashMap<>();
        res.put("type", type);
        res.put("reply", text);
        return res;
    }
}
