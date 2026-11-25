package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.LogEntryDTO;
import com.nibbank.monitor.controller.dto.TransactionTraceDTO;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.util.PageRequests;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.Locale;
import java.util.Set;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.TransactionHopRepository;
import com.nibbank.monitor.repository.TransactionTraceRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** FR-2.3 Transactions ledger. All responses are PII-masked DTOs. */
@RestController
@RequestMapping("/api/transactions")
@PreAuthorize("hasAuthority('LOGS_VIEW')")
@Tag(name = "Transaction Correlation", description = "Multi-hop payment journey tracing, per-hop latency measurement, and linked log exploration.")
public class TransactionController {

    private static final List<String> TRACE_STATUSES = List.of("SUCCESS", "FAILED", "IN_PROGRESS", "TIMED_OUT");
    private static final Set<String> SORTABLE = Set.of("startTime", "endTime", "status", "totalLatencyMs", "amount", "transactionId", "id");

    private final TransactionTraceRepository traceRepository;
    private final TransactionHopRepository hopRepository;
    private final LogEntryRepository logEntryRepository;

    private final com.nibbank.monitor.service.TelemetryTrendService trendService;
    private final com.nibbank.monitor.service.TelemetryStatsService statsService;

    public TransactionController(TransactionTraceRepository traceRepository,
                                 TransactionHopRepository hopRepository,
                                 LogEntryRepository logEntryRepository,
                                 com.nibbank.monitor.service.TelemetryTrendService trendService,
                                 com.nibbank.monitor.service.TelemetryStatsService statsService) {
        this.trendService = trendService;
        this.statsService = statsService;
        this.traceRepository = traceRepository;
        this.hopRepository = hopRepository;
        this.logEntryRepository = logEntryRepository;
    }

    @Operation(summary = "List correlated transactions", description = "Paginated transactions with a status filter. Search: transaction-ID prefix, exact IPS message id or bank code, or a complete account/phone number (exact, audited). Names and partial numbers are not searchable.")
    @GetMapping
    public ResponseEntity<Map<String, Object>> getTransactions(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "startTime") String sortBy,
            @RequestParam(defaultValue = "desc") String direction,
            org.springframework.security.core.Authentication authentication) {

        Pageable pageable = PageRequests.of(page, size, sortBy, direction, SORTABLE);
        if (search != null && search.length() > 200) {
            throw ApiException.badRequest("Search text must be at most 200 characters");
        }

        Specification<TransactionTrace> spec = Specification.where(null);

        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            String wanted = status.trim().toUpperCase(Locale.ROOT);
            if (!TRACE_STATUSES.contains(wanted)) {
                throw ApiException.badRequest("Parameter 'status' must be one of: ALL, " + String.join(", ", TRACE_STATUSES));
            }
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), wanted));
        }

        if (search != null && !search.isBlank()) {
            com.nibbank.monitor.persistence.TransactionSearch.Plan plan = com.nibbank.monitor.persistence.TransactionSearch.plan(search);
            if (plan.touchesCustomerData()) {
                org.slf4j.LoggerFactory.getLogger("SECURITY_AUDIT").info("PII_LOOKUP user={} scope=TRANSACTIONS term={}",
                    com.nibbank.monitor.util.LogSanitizer.clean(authentication.getName()),
                    com.nibbank.monitor.util.LogSanitizer.clean(com.nibbank.monitor.util.PiiMasker.maskText(plan.term())));
            }
            spec = spec.and(com.nibbank.monitor.persistence.TransactionSearch.toSpecification(plan));
        }

        Page<TransactionTrace> paged = traceRepository.findAll(spec, pageable);

        Map<String, Object> res = new HashMap<>();
        res.put("transactions", paged.getContent().stream().map(TransactionTraceDTO::from).toList());
        res.put("currentPage", paged.getNumber());
        res.put("totalItems", paged.getTotalElements());
        res.put("totalPages", paged.getTotalPages());

        return ResponseEntity.ok(res);
    }

    @Operation(summary = "Get transaction trace by ID", description = "Retrieves end-to-end multi-hop trace breakdown including each hop sequence, node name, duration, and execution status.")
    @GetMapping("/{txId}")
    public ResponseEntity<TransactionTraceDTO> getTransactionByTxId(@PathVariable String txId) {
        return traceRepository.findByTransactionId(txId)
            .map(t -> ResponseEntity.ok(TransactionTraceDTO.from(t)))
            .orElseThrow(() -> ApiException.notFound("Transaction not found"));
    }

    @Operation(summary = "Get raw logs linked to transaction", description = "Fetches all atomic log entries originating across all monitored banking servers that share the specified transaction ID.")
    @GetMapping("/{txId}/logs")
    public ResponseEntity<List<LogEntryDTO>> getCorrelatedLogsForTransaction(@PathVariable String txId) {
        Specification<LogEntry> spec = (root, query, cb) -> cb.equal(root.get("transactionId"), txId.trim());
        List<LogEntry> entries = logEntryRepository.findAll(spec, Sort.by("timestamp").ascending());
        List<LogEntryDTO> dtoList = entries.stream()
            .map(e -> LogEntryDTO.fromEntity(e, true))
            .toList();
        return ResponseEntity.ok(dtoList);
    }

    /** Dashboard trend: transaction outcomes and average latency per hour (24h) or day (7d / 30d). */
    @Operation(summary = "Transaction outcomes time series", description = "Time-series success/failure volumes and average end-to-end latency for dashboard charting.")
    @GetMapping("/stats/timeseries")
    public ResponseEntity<com.nibbank.monitor.service.TelemetryTrendService.Series<com.nibbank.monitor.service.TelemetryTrendService.TxPoint>> getTransactionTimeseries(
            @RequestParam(defaultValue = "24h") String range) {
        return ResponseEntity.ok(trendService.transactionOutcomes(com.nibbank.monitor.service.TelemetryTrendService.Range.parse(range)));
    }

    @Operation(summary = "Transaction performance statistics", description = "Counts of transactions by status (total, success, failed, in progress), the number of stored hops, and the average end-to-end latency of the last 24 hours.")
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getTransactionStats() {
        return ResponseEntity.ok(statsService.transactionStats());
    }
}
