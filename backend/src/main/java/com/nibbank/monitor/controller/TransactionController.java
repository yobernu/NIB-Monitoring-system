package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.LogEntryDTO;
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

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

    private final TransactionTraceRepository traceRepository;
    private final TransactionHopRepository hopRepository;
    private final LogEntryRepository logEntryRepository;

    public TransactionController(TransactionTraceRepository traceRepository,
                                 TransactionHopRepository hopRepository,
                                 LogEntryRepository logEntryRepository) {
        this.traceRepository = traceRepository;
        this.hopRepository = hopRepository;
        this.logEntryRepository = logEntryRepository;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> getTransactions(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "startTime") String sortBy,
            @RequestParam(defaultValue = "desc") String direction) {

        Sort sort = "asc".equalsIgnoreCase(direction) ? Sort.by(sortBy).ascending() : Sort.by(sortBy).descending();
        Pageable pageable = PageRequest.of(page, size, sort);

        Specification<TransactionTrace> spec = Specification.where(null);

        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status.trim().toUpperCase()));
        }

        if (search != null && !search.isBlank()) {
            String pattern = "%" + search.trim().toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("transactionId")), pattern),
                cb.like(cb.lower(root.get("sourceAccount")), pattern),
                cb.like(cb.lower(root.get("destinationAccount")), pattern),
                cb.like(cb.lower(root.get("debtorName")), pattern),
                cb.like(cb.lower(root.get("creditorName")), pattern),
                cb.like(cb.lower(root.get("senderBank")), pattern),
                cb.like(cb.lower(root.get("receiverBank")), pattern),
                cb.like(cb.lower(root.get("remarks")), pattern),
                cb.like(cb.lower(root.get("ipsMessageId")), pattern)
            ));
        }

        Page<TransactionTrace> paged = traceRepository.findAll(spec, pageable);

        Map<String, Object> res = new HashMap<>();
        res.put("transactions", paged.getContent());
        res.put("currentPage", paged.getNumber());
        res.put("totalItems", paged.getTotalElements());
        res.put("totalPages", paged.getTotalPages());

        return ResponseEntity.ok(res);
    }

    @GetMapping("/{txId}")
    public ResponseEntity<TransactionTrace> getTransactionByTxId(@PathVariable String txId) {
        return traceRepository.findByTransactionId(txId)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/{txId}/logs")
    public ResponseEntity<List<LogEntryDTO>> getCorrelatedLogsForTransaction(@PathVariable String txId) {
        Specification<LogEntry> spec = (root, query, cb) -> cb.equal(root.get("transactionId"), txId.trim());
        List<LogEntry> entries = logEntryRepository.findAll(spec, Sort.by("timestamp").ascending());
        List<LogEntryDTO> dtoList = entries.stream()
            .map(e -> LogEntryDTO.fromEntity(e, true))
            .toList();
        return ResponseEntity.ok(dtoList);
    }

    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getTransactionStats() {
        long total = traceRepository.count();
        long success = traceRepository.countByStatus("SUCCESS");
        long failed = traceRepository.countByStatus("FAILED");
        long inProgress = traceRepository.countByStatus("IN_PROGRESS");
        Double avgLatency = traceRepository.getAverageLatencySince(LocalDateTime.now().minusHours(24));
        long totalHops = hopRepository.count();

        Map<String, Object> stats = new HashMap<>();
        stats.put("totalTransactions", total);
        stats.put("successCount", success);
        stats.put("failedCount", failed);
        stats.put("inProgressCount", inProgress);
        stats.put("averageLatencyMs", avgLatency != null ? Math.round(avgLatency * 10.0) / 10.0 : 0.0);
        stats.put("activeHops", totalHops);

        return ResponseEntity.ok(stats);
    }
}
