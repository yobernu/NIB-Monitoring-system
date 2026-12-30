package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.repository.TransactionTraceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.ToIntFunction;

/**
 * Builds transaction traces from log entries that carry a transaction reference (FR-5).
 * <ul>
 *   <li>One hop per (node, service); a hop spans its first to its last entry.</li>
 *   <li>Hops are ranked chronologically by their first entry; the node profile's pipeline order only breaks ties.</li>
 *   <li>The trace's channel is the channel of its earliest entry, and every entry of the transaction is then
 *       stamped with it: a channel says how the transaction reached the bank, so all four nodes that handle one
 *       transfer report the same channel rather than each reporting itself (issue #3).</li>
 *   <li>Response codes and reject reasons are kept on hops and trace; the status is re-derived from all stored
 *       evidence after every chunk ({@link TraceStatusEvaluator}), so it does not depend on arrival order.</li>
 *   <li>{@code updatedAt} records the arrival time of the latest evidence (used by {@link TraceTimeoutService}).</li>
 * </ul>
 */
@Service
public class TransactionCorrelationService {

    private final TransactionTraceRepository traceRepository;
    private final ServerNodeRepository serverNodeRepository;
    private final LogEntryRepository logEntryRepository;
    private final Clock clock;

    public TransactionCorrelationService(TransactionTraceRepository traceRepository,
                                         ServerNodeRepository serverNodeRepository,
                                         LogEntryRepository logEntryRepository,
                                         Clock clock) {
        this.traceRepository = traceRepository;
        this.serverNodeRepository = serverNodeRepository;
        this.logEntryRepository = logEntryRepository;
        this.clock = clock;
    }

    /** Pipeline order and terminal flag of the registered nodes (a handful of rows, read once per chunk). */
    record Profiles(Map<String, Integer> order, Set<String> terminal) {

        static Profiles of(List<ServerNode> nodes) {
            Map<String, Integer> order = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            Set<String> terminal = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for (ServerNode n : nodes) {
                if (n.getPipelineOrder() != null) {
                    order.put(n.getName(), n.getPipelineOrder());
                }
                if (n.isTerminalHop()) {
                    terminal.add(n.getName());
                }
            }
            return new Profiles(order, terminal);
        }

        int orderOf(String server) {
            return server == null ? Integer.MAX_VALUE : order.getOrDefault(server, Integer.MAX_VALUE);
        }
    }

    /**
     * Correlates every transactional entry of an ingestion chunk (inside the caller's transaction).
     * <p>
     * All traces of the chunk are loaded with their hops in one query. There is no JVM-wide lock: two writers
     * racing to create the same trace collide on the unique transaction_id index, the chunk rolls back and is
     * retried, and the retry finds the existing trace. Look-ups are case-insensitive (MySQL column collation).
     */
    @Transactional
    public void correlateAll(List<LogEntry> entries) {
        List<LogEntry> transactional = entries.stream()
            .filter(e -> e.getTransactionId() != null && !e.getTransactionId().isBlank())
            .toList();
        if (transactional.isEmpty()) {
            return;
        }
        Map<String, TransactionTrace> traces = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Set<String> ids = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        transactional.forEach(e -> ids.add(e.getTransactionId()));
        for (TransactionTrace t : traceRepository.findAllWithHopsByTransactionIdIn(ids)) {
            traces.put(t.getTransactionId(), t);
        }
        // The channel each trace had before this chunk, so we can tell when a late-arriving earlier hop moves the
        // entry point and the rows already stored for that transaction have to be re-stamped.
        Map<String, String> channelBefore = new HashMap<>();
        traces.values().forEach(t -> channelBefore.put(t.getTransactionId(), t.getChannel()));
        Set<TransactionTrace> touched = new LinkedHashSet<>();
        for (LogEntry e : transactional) {
            TransactionTrace trace = traces.computeIfAbsent(e.getTransactionId(),
                id -> traceRepository.save(new TransactionTrace(id, e.getChannel(), e.getTimestamp())));
            apply(trace, e);
            touched.add(trace);
        }
        Profiles profiles = Profiles.of(serverNodeRepository.findAll());
        LocalDateTime now = LocalDateTime.now(clock);
        for (TransactionTrace trace : touched) {
            recomputeTimings(trace, profiles::orderOf);
            trace.getHops().forEach(h -> h.setStatus(TraceStatusEvaluator.hopStatus(h)));
            String status = TraceStatusEvaluator.traceStatus(trace, profiles.terminal()::contains);
            trace.setStatus(status);
            trace.setFailureReason(TraceStatusEvaluator.FAILED.equals(status)
                ? clip(TraceStatusEvaluator.failureReason(trace), 500) : null);
            trace.setUpdatedAt(now);
        }
        applyChannelToEntries(transactional, touched, channelBefore);
    }

    /**
     * Gives every entry of a transaction the channel of its first hop.
     * <p>
     * The entries of this chunk are managed, so setting the field is enough. Rows stored by an earlier chunk are
     * only wrong when the entry point has just moved — a hop arrived that is earlier than everything seen so far —
     * and only then is the (indexed) bulk update worth running. A trace created in this chunk has no earlier rows.
     */
    private void applyChannelToEntries(List<LogEntry> transactional, Set<TransactionTrace> touched,
                                       Map<String, String> channelBefore) {
        Map<String, String> channelOf = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (TransactionTrace trace : touched) {
            if (trace.getChannel() != null) {
                channelOf.put(trace.getTransactionId(), trace.getChannel());
            }
        }
        for (LogEntry e : transactional) {
            String channel = channelOf.get(e.getTransactionId());
            if (channel != null && !channel.equals(e.getChannel())) {
                e.setChannel(channel);
            }
        }
        for (TransactionTrace trace : touched) {
            String channel = trace.getChannel();
            String before = channelBefore.get(trace.getTransactionId());
            if (channel != null && before != null && !channel.equals(before)) {
                logEntryRepository.applyChannelToTransaction(trace.getTransactionId(), channel);
            }
        }
    }

    /** Single-entry convenience (same rules as {@link #correlateAll}). */
    @Transactional
    public TransactionTrace correlate(LogEntry logEntry) {
        if (logEntry.getTransactionId() == null || logEntry.getTransactionId().isBlank()) {
            return null; // not transactional (system / infrastructure entry)
        }
        correlateAll(List.of(logEntry));
        return traceRepository.findByTransactionId(logEntry.getTransactionId()).orElse(null);
    }

    private void apply(TransactionTrace trace, LogEntry e) {
        if (trace.getSourceAccount() == null) {
            trace.setSourceAccount(e.getAccountNumber());
        }
        if (trace.getDestinationAccount() == null) {
            trace.setDestinationAccount(e.getCreditorAccount());
        }
        if (trace.getDebtorName() == null) {
            trace.setDebtorName(e.getDebtorName());
        }
        if (trace.getCreditorName() == null) {
            trace.setCreditorName(e.getCreditorName());
        }
        if (trace.getSenderBank() == null) {
            trace.setSenderBank(e.getSenderBank());
        }
        if (trace.getReceiverBank() == null) {
            trace.setReceiverBank(e.getReceiverBank());
        }
        if (trace.getIpsMessageId() == null) {
            trace.setIpsMessageId(e.getIpsMessageId());
        }
        if (trace.getRemarks() == null) {
            trace.setRemarks(e.getRemarks());
        }
        if (trace.getPhoneNumber() == null) {
            trace.setPhoneNumber(e.getPhoneNumber());
        }
        if (trace.getAmount() == null) {
            trace.setAmount(e.getAmount());
        }
        if (trace.getCurrency() == null) {
            trace.setCurrency(e.getCurrency());
        }
        trace.setExecutionStatus(TraceStatusEvaluator.decisiveCode(trace.getExecutionStatus(), e.getExecutionStatus()));
        trace.setResponseCode(clip(TraceStatusEvaluator.decisiveCode(trace.getResponseCode(), e.getResponseCode()), 20));
        if (trace.getRejectReason() == null && e.getReasonText() != null) {
            trace.setRejectReason(clip(e.getReasonText(), 255));
        }

        // The channel is the one of the earliest entry (order-independent)
        LocalDateTime earliest = trace.getHops().stream().map(TransactionHop::getRequestTimestamp)
            .filter(java.util.Objects::nonNull).min(LocalDateTime::compareTo).orElse(null);
        if (e.getChannel() != null && (trace.getChannel() == null || earliest == null || e.getTimestamp().isBefore(earliest))) {
            trace.setChannel(e.getChannel());
        }

        TransactionHop hop = trace.getHops().stream()
            .filter(h -> h.getServerName().equalsIgnoreCase(e.getServerName()) && h.getServiceName().equalsIgnoreCase(e.getServiceName()))
            .findFirst()
            .orElse(null);
        LocalDateTime ts = e.getTimestamp();
        if (hop == null) {
            hop = new TransactionHop();
            hop.setServerName(e.getServerName());
            hop.setServiceName(e.getServiceName());
            hop.setRequestTimestamp(ts);
            hop.setResponseTimestamp(ts);
            hop.setLogEntryId(e.getId());
            hop.setHopOrder(trace.getHops().size() + 1); // re-ranked chronologically below
            trace.addHop(hop);
        } else {
            if (hop.getRequestTimestamp() == null || ts.isBefore(hop.getRequestTimestamp())) {
                hop.setRequestTimestamp(ts);
                hop.setLogEntryId(e.getId());
            }
            if (hop.getResponseTimestamp() == null || ts.isAfter(hop.getResponseTimestamp())) {
                hop.setResponseTimestamp(ts);
            }
        }
        if ((e.getLogLevel() == LogLevel.ERROR || e.getLogLevel() == LogLevel.CRITICAL) && hop.getErrorMessage() == null) {
            hop.setErrorMessage(clip(extractError(e), TransactionHop.ERROR_MESSAGE_LENGTH));
        }
        String code = TraceStatusEvaluator.decisiveCode(hop.getResponseCode(), e.getResponseCode());
        hop.setResponseCode(clip(TraceStatusEvaluator.decisiveCode(code, e.getExecutionStatus()), 20));
    }

    /**
     * Ranks hops chronologically (first entry; pipeline order, then node and service name break ties) and derives
     * all latencies from the observed log timestamps (no defaults, no floors):
     * <ul>
     *   <li>first hop: its own processing time (last entry - first entry);</li>
     *   <li>every later hop: time since the previous hop started (hand-off latency);</li>
     *   <li>trace: first entry of the first hop to the last entry of any hop.</li>
     * </ul>
     */
    static void recomputeTimings(TransactionTrace trace, ToIntFunction<String> pipelineOrder) {
        List<TransactionHop> ordered = trace.getHops().stream()
            .filter(h -> h.getRequestTimestamp() != null)
            .sorted(Comparator.comparing(TransactionHop::getRequestTimestamp)
                .thenComparingInt(h -> pipelineOrder.applyAsInt(h.getServerName()))
                .thenComparing(TransactionHop::getServerName, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(TransactionHop::getServiceName, String.CASE_INSENSITIVE_ORDER))
            .toList();
        if (ordered.isEmpty()) {
            return;
        }
        LocalDateTime start = ordered.get(0).getRequestTimestamp();
        LocalDateTime end = start;
        TransactionHop previous = null;
        int rank = 0;
        for (TransactionHop hop : ordered) {
            hop.setHopOrder(++rank);
            LocalDateTime last = hop.getResponseTimestamp() != null ? hop.getResponseTimestamp() : hop.getRequestTimestamp();
            if (last.isAfter(end)) {
                end = last;
            }
            long latency = previous == null
                ? Duration.between(hop.getRequestTimestamp(), last).toMillis()
                : Duration.between(previous.getRequestTimestamp(), hop.getRequestTimestamp()).toMillis();
            hop.setLatencyMs(Math.max(0, latency));
            previous = hop;
        }
        trace.setStartTime(start);
        trace.setEndTime(end);
        trace.setTotalLatencyMs(Duration.between(start, end).toMillis());
    }

    private static String extractError(LogEntry logEntry) {
        if (logEntry.getExceptionDetails() != null && !logEntry.getExceptionDetails().isBlank()) {
            return logEntry.getMessage() == null || logEntry.getMessage().isBlank()
                ? logEntry.getExceptionDetails()
                : logEntry.getMessage() + " — " + logEntry.getExceptionDetails();
        }
        return logEntry.getMessage();
    }

    private static String clip(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
