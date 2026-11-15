package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.repository.TransactionHopRepository;
import com.nibbank.monitor.repository.TransactionTraceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

@Service
public class TransactionCorrelationService {

    private static final Logger log = LoggerFactory.getLogger(TransactionCorrelationService.class);

    private final TransactionTraceRepository traceRepository;
    private final TransactionHopRepository hopRepository;

    public TransactionCorrelationService(TransactionTraceRepository traceRepository,
                                         TransactionHopRepository hopRepository) {
        this.traceRepository = traceRepository;
        this.hopRepository = hopRepository;
    }

    /**
     * Correlates every transactional line of an ingestion chunk (inside the caller's transaction).
     * <p>
     * All traces of the chunk are loaded with their hops in one query; lines are then applied in file
     * order. There is no JVM-wide lock: two writers racing to create the same trace collide on the unique
     * transaction_id index, the chunk rolls back and is retried, and the retry finds the existing trace.
     * Look-ups are case-insensitive, matching the MySQL column collation.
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
        Set<TransactionTrace> touched = new LinkedHashSet<>();
        for (LogEntry e : transactional) {
            TransactionTrace trace = traces.computeIfAbsent(e.getTransactionId(), id -> traceRepository.save(
                new TransactionTrace(id, e.getChannel() != null ? e.getChannel() : "SUPERAPP", e.getTimestamp())));
            apply(trace, e);
            touched.add(trace);
        }
        touched.forEach(TransactionCorrelationService::recomputeTimings);
    }

    /** Single-line convenience (same rules as {@link #correlateAll}). */
    @Transactional
    public TransactionTrace correlate(LogEntry logEntry) {
        if (logEntry.getTransactionId() == null || logEntry.getTransactionId().isBlank()) {
            return null; // Non-transactional log (system/infra)
        }
        correlateAll(List.of(logEntry));
        return traceRepository.findByTransactionId(logEntry.getTransactionId()).orElse(null);
    }

    private void apply(TransactionTrace trace, LogEntry logEntry) {
        // Enrich trace metadata if missing
        if (trace.getSourceAccount() == null && logEntry.getAccountNumber() != null) {
            trace.setSourceAccount(logEntry.getAccountNumber());
        }
        if (trace.getDestinationAccount() == null && logEntry.getCreditorAccount() != null) {
            trace.setDestinationAccount(logEntry.getCreditorAccount());
        }
        if (trace.getDebtorName() == null && logEntry.getDebtorName() != null) {
            trace.setDebtorName(logEntry.getDebtorName());
        }
        if (trace.getCreditorName() == null && logEntry.getCreditorName() != null) {
            trace.setCreditorName(logEntry.getCreditorName());
        }
        if (trace.getSenderBank() == null && logEntry.getSenderBank() != null) {
            trace.setSenderBank(logEntry.getSenderBank());
        }
        if (trace.getReceiverBank() == null && logEntry.getReceiverBank() != null) {
            trace.setReceiverBank(logEntry.getReceiverBank());
        }
        if (trace.getIpsMessageId() == null && logEntry.getIpsMessageId() != null) {
            trace.setIpsMessageId(logEntry.getIpsMessageId());
        }
        if (logEntry.getExecutionStatus() != null) {
            trace.setExecutionStatus(logEntry.getExecutionStatus());
        }
        if (trace.getRemarks() == null && logEntry.getRemarks() != null) {
            trace.setRemarks(logEntry.getRemarks());
        }
        if (trace.getPhoneNumber() == null && logEntry.getPhoneNumber() != null) {
            trace.setPhoneNumber(logEntry.getPhoneNumber());
        }
        if (trace.getAmount() == null && logEntry.getAmount() != null) {
            trace.setAmount(logEntry.getAmount());
        }
        if (logEntry.getCurrency() != null) {
            trace.setCurrency(logEntry.getCurrency());
        }

        // Determine Hop Order based on architectural pipeline
        int hopOrder = determineHopOrder(logEntry.getServerName(), trace.getHops().size());

        // Check if hop already exists for this server & service to avoid duplicates
        boolean hopExists = trace.getHops().stream().anyMatch(h ->
            h.getServerName().equalsIgnoreCase(logEntry.getServerName()) &&
            h.getServiceName().equalsIgnoreCase(logEntry.getServiceName())
        );

        TransactionHop hop;
        boolean isFailure = logEntry.getLogLevel() == LogLevel.ERROR || logEntry.getLogLevel() == LogLevel.CRITICAL;

        LocalDateTime ts = logEntry.getTimestamp();
        if (hopExists) {
            hop = trace.getHops().stream().filter(h ->
                h.getServerName().equalsIgnoreCase(logEntry.getServerName()) &&
                h.getServiceName().equalsIgnoreCase(logEntry.getServiceName())
            ).findFirst().get();

            // A hop spans from its first to its last log line (lines may arrive out of order)
            if (hop.getRequestTimestamp() == null || ts.isBefore(hop.getRequestTimestamp())) {
                hop.setRequestTimestamp(ts);
            }
            if (hop.getResponseTimestamp() == null || ts.isAfter(hop.getResponseTimestamp())) {
                hop.setResponseTimestamp(ts);
            }
            if (isFailure) {
                hop.setStatus("FAILED");
                hop.setErrorMessage(extractError(logEntry));
            }
        } else {
            hop = new TransactionHop();
            hop.setTrace(trace);
            hop.setHopOrder(hopOrder);
            hop.setServerName(logEntry.getServerName());
            hop.setServiceName(logEntry.getServiceName());
            hop.setRequestTimestamp(ts);
            hop.setResponseTimestamp(ts);
            hop.setLogEntryId(logEntry.getId());
            hop.setStatus(isFailure ? "FAILED" : "SUCCESS");

            if (isFailure) {
                hop.setErrorMessage(extractError(logEntry));
            }

            trace.addHop(hop);
        }

        // Update Trace status
        if (isFailure || "RJCT".equalsIgnoreCase(logEntry.getExecutionStatus())) {
            trace.setStatus("FAILED");
            trace.setFailureReason(extractError(logEntry));
        } else if ("ACSC".equalsIgnoreCase(logEntry.getExecutionStatus()) || "SETTLED".equalsIgnoreCase(logEntry.getExecutionStatus())) {
            trace.setStatus("SUCCESS");
        } else if (isTerminalHop(logEntry.getServerName()) && !"FAILED".equals(trace.getStatus())) {
            trace.setStatus("SUCCESS");
        }

    }

    /**
     * Derives all latencies from the observed log timestamps (no defaults, no floors):
     * <ul>
     *   <li>hops are taken in chronological order of their first log line;</li>
     *   <li>first hop: its own processing time (last line - first line);</li>
     *   <li>every later hop: time since the previous hop started (hand-off latency);</li>
     *   <li>trace: first line of the first hop to the last line of any hop.</li>
     * </ul>
     */
    static void recomputeTimings(TransactionTrace trace) {
        java.util.List<TransactionHop> ordered = trace.getHops().stream()
            .filter(h -> h.getRequestTimestamp() != null)
            .sorted(java.util.Comparator.comparing(TransactionHop::getRequestTimestamp))
            .toList();
        if (ordered.isEmpty()) {
            return;
        }
        LocalDateTime start = ordered.get(0).getRequestTimestamp();
        LocalDateTime end = start;
        TransactionHop previous = null;
        for (TransactionHop hop : ordered) {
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

    private int determineHopOrder(String serverName, int currentHopCount) {
        if (serverName == null) return currentHopCount + 1;
        String lower = serverName.toLowerCase();
        if (lower.contains("superapp")) return 1;
        if (lower.contains("wso2")) return 2;
        if (lower.contains("ethswitch")) return 3;
        if (lower.contains("t24")) return 4;
        return currentHopCount + 1;
    }

    private boolean isTerminalHop(String serverName) {
        if (serverName == null) return false;
        String lower = serverName.toLowerCase();
        return lower.contains("t24") || lower.contains("ethswitch");
    }

    private String extractError(LogEntry logEntry) {
        if (logEntry.getExceptionDetails() != null && !logEntry.getExceptionDetails().isBlank()) {
            return logEntry.getExceptionDetails();
        }
        return logEntry.getMessage();
    }
}
