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
import java.util.Optional;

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

    @Transactional
    public synchronized TransactionTrace correlate(LogEntry logEntry) {
        String txId = logEntry.getTransactionId();
        if (txId == null || txId.isBlank()) {
            return null; // Non-transactional log (system/infra)
        }

        TransactionTrace trace = traceRepository.findByTransactionId(txId)
            .orElseGet(() -> {
                TransactionTrace newTrace = new TransactionTrace(txId,
                    logEntry.getChannel() != null ? logEntry.getChannel() : "SUPERAPP",
                    logEntry.getTimestamp());
                newTrace.setId(null); // Ensure null ID for GenerationType.IDENTITY
                return traceRepository.saveAndFlush(newTrace);
            });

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

        if (hopExists) {
            hop = trace.getHops().stream().filter(h ->
                h.getServerName().equalsIgnoreCase(logEntry.getServerName()) &&
                h.getServiceName().equalsIgnoreCase(logEntry.getServiceName())
            ).findFirst().get();

            hop.setResponseTimestamp(logEntry.getTimestamp());
            if (isFailure) {
                hop.setStatus("FAILED");
                hop.setErrorMessage(extractError(logEntry));
            }
            if (hop.getRequestTimestamp() != null && hop.getResponseTimestamp() != null) {
                long hopMs = Math.max(1, Duration.between(hop.getRequestTimestamp(), hop.getResponseTimestamp()).toMillis());
                hop.setLatencyMs(hopMs);
            }
        } else {
            hop = new TransactionHop();
            hop.setId(null); // Ensure null ID for GenerationType.IDENTITY
            hop.setTrace(trace);
            hop.setHopOrder(hopOrder);
            hop.setServerName(logEntry.getServerName());
            hop.setServiceName(logEntry.getServiceName());
            hop.setRequestTimestamp(logEntry.getTimestamp());
            hop.setResponseTimestamp(logEntry.getTimestamp().plusNanos(45_000_000));
            hop.setLatencyMs(45L);
            hop.setLogEntryId(logEntry.getId());
            hop.setStatus(isFailure ? "FAILED" : "SUCCESS");

            if (isFailure) {
                hop.setErrorMessage(extractError(logEntry));
            }

            trace.addHop(hop);
        }

        // Update Trace status and overall timing
        if (isFailure || "RJCT".equalsIgnoreCase(logEntry.getExecutionStatus())) {
            trace.setStatus("FAILED");
            trace.setFailureReason(extractError(logEntry));
        } else if ("ACSC".equalsIgnoreCase(logEntry.getExecutionStatus()) || "SETTLED".equalsIgnoreCase(logEntry.getExecutionStatus())) {
            trace.setStatus("SUCCESS");
        } else if (isTerminalHop(logEntry.getServerName()) && !"FAILED".equals(trace.getStatus())) {
            trace.setStatus("SUCCESS");
        }

        trace.setEndTime(logEntry.getTimestamp());
        if (trace.getStartTime() != null && trace.getEndTime() != null) {
            long totalMs = Math.max(15, Duration.between(trace.getStartTime(), trace.getEndTime()).toMillis());
            trace.setTotalLatencyMs(totalMs);
        }

        return traceRepository.saveAndFlush(trace);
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
