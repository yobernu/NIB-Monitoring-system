package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.LogEntryDTO;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.repository.AlertEventRepository;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.service.LogIngestionService;
import com.nibbank.monitor.service.PiiAuditService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/logs")
public class LogController {

    private final LogEntryRepository logEntryRepository;
    private final AlertEventRepository alertEventRepository;
    private final PiiAuditService piiAuditService;
    private final LogIngestionService logIngestionService;

    public LogController(LogEntryRepository logEntryRepository,
                         AlertEventRepository alertEventRepository,
                         PiiAuditService piiAuditService,
                         LogIngestionService logIngestionService) {
        this.logEntryRepository = logEntryRepository;
        this.alertEventRepository = alertEventRepository;
        this.piiAuditService = piiAuditService;
        this.logIngestionService = logIngestionService;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> getLogs(
            @RequestParam(required = false) String serverName,
            @RequestParam(required = false) LogLevel logLevel,
            @RequestParam(required = false) Boolean isOnline,
            @RequestParam(required = false) Boolean businessOnly,
            @RequestParam(required = false) Boolean onlyTransactions,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "timestamp") String sortBy,
            @RequestParam(defaultValue = "desc") String direction) {

        Sort sort = "asc".equalsIgnoreCase(direction) ? Sort.by(sortBy).ascending() : Sort.by(sortBy).descending();
        Pageable pageable = PageRequest.of(page, size, sort);

        Specification<LogEntry> spec = Specification.where(null);

        if (serverName != null && !serverName.isBlank() && !"ALL".equalsIgnoreCase(serverName)) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("serverName"), serverName.trim()));
        }

        if (logLevel != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("logLevel"), logLevel));
        }

        if (isOnline != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("isOnline"), isOnline));
        }

        Boolean filterBusinessOnly = (businessOnly != null && businessOnly) || (onlyTransactions != null && onlyTransactions);
        if (filterBusinessOnly) {
            spec = spec.and((root, query, cb) -> cb.and(
                cb.isNotNull(root.get("transactionId")),
                cb.notEqual(cb.trim(root.get("transactionId")), ""),
                cb.notEqual(cb.trim(root.get("transactionId")), "N/A")
            ));
        }

        if (search != null && !search.isBlank()) {
            String pattern = "%" + search.trim().toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("message")), pattern),
                cb.like(cb.lower(root.get("serviceName")), pattern),
                cb.like(cb.lower(root.get("transactionId")), pattern),
                cb.like(cb.lower(root.get("accountNumber")), pattern),
                cb.like(cb.lower(root.get("phoneNumber")), pattern)
            ));
        }

        Page<LogEntry> pagedResult = logEntryRepository.findAll(spec, pageable);
        List<LogEntryDTO> dtoList = pagedResult.getContent().stream()
            .map(e -> LogEntryDTO.fromEntity(e, true))
            .toList();

        Map<String, Object> response = new HashMap<>();
        response.put("logs", dtoList);
        response.put("currentPage", pagedResult.getNumber());
        response.put("totalItems", pagedResult.getTotalElements());
        response.put("totalPages", pagedResult.getTotalPages());

        return ResponseEntity.ok(response);
    }

    @GetMapping("/{id}")
    public ResponseEntity<LogEntryDTO> getLogById(@PathVariable Long id) {
        return logEntryRepository.findById(id)
            .map(e -> ResponseEntity.ok(LogEntryDTO.fromEntity(e, true)))
            .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/unmask")
    public ResponseEntity<?> unmaskCustomerPii(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> requestBody,
            Authentication authentication,
            HttpServletRequest request) {

        String username = authentication != null ? authentication.getName() : "ANONYMOUS_OPERATOR";
        String justification = requestBody != null && requestBody.containsKey("justification")
            ? requestBody.get("justification")
            : "Authorized compliance investigation";

        String clientIp = request.getRemoteAddr();

        try {
            Map<String, String> unmasked = piiAuditService.unmaskLogPii(id, username, justification, clientIp);
            return ResponseEntity.ok(unmasked);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getStats() {
        long totalLogs = logEntryRepository.count();
        long infoCount = logEntryRepository.countByLogLevel(LogLevel.INFO);
        long warnCount = logEntryRepository.countByLogLevel(LogLevel.WARN);
        long errorCount = logEntryRepository.countByLogLevel(LogLevel.ERROR);
        long critCount = logEntryRepository.countByLogLevel(LogLevel.CRITICAL);
        long onlineCount = logEntryRepository.countByIsOnline(true);
        long historicalCount = logEntryRepository.countByIsOnline(false);
        long activeAlerts = alertEventRepository.countByAcknowledgedFalse();

        Map<String, Object> stats = new HashMap<>();
        stats.put("totalLogs", totalLogs);
        stats.put("infoCount", infoCount);
        stats.put("warnCount", warnCount);
        stats.put("errorCount", errorCount);
        stats.put("criticalCount", critCount);
        stats.put("onlineCount", onlineCount);
        stats.put("historicalCount", historicalCount);
        stats.put("activeAlerts", activeAlerts);

        return ResponseEntity.ok(stats);
    }

    @PostMapping("/simulate")
    public ResponseEntity<Map<String, Object>> simulateLiveLogStream() {
        // Simulates an incoming real-time payment transaction across servers in "Online" mode
        long rnd = System.currentTimeMillis() % 10000;
        String txId = "TX-LIVE-" + rnd;
        String phone = "+2519" + String.format("%08d", (int)(Math.random() * 100000000));
        String acc = "7000" + String.format("%08d", (int)(Math.random() * 100000000));

        // Hop 1: SuperApp
        String superappLine = String.format("%s | INFO | nib-superapp-srv01 | LiveTransferService | %s | %s | %s | 750.00 | Real-time live customer payment initiated",
            LocalDateTime.now().toString().replace("T", " ").substring(0, 23), txId, phone, acc);
        logIngestionService.ingestLogLine(superappLine, "PIPE_DELIMITED", "nib-superapp-srv01", true);

        // Hop 2: WSO2 ESB
        String wso2Line = String.format("[%s] [INFO] [nib-wso2-esb01] [LiveMediator] <TransactionId>%s</TransactionId><PhoneNumber>%s</PhoneNumber><SenderAccount>%s</SenderAccount><Amount>750.00</Amount><Message>Payment routed to T24 core successfully</Message>",
            LocalDateTime.now().toString().replace("T", " ").substring(0, 23), txId, phone, acc);
        logIngestionService.ingestLogLine(wso2Line, "XML_BRACKETED", "nib-wso2-esb01", true);

        // Hop 3: T24 Core
        String t24Line = String.format("%s [INFO] nib-t24-core01 T24LivePosting: %s Account %s debited 750.00 ETB ledger updated",
            LocalDateTime.now().toString().replace("T", " ").substring(0, 23), txId, acc);
        logIngestionService.ingestLogLine(t24Line, "STANDARD", "nib-t24-core01", true);

        Map<String, Object> res = new HashMap<>();
        res.put("message", "Simulated live multi-hop transaction ingested into Online mode");
        res.put("transactionId", txId);
        return ResponseEntity.ok(res);
    }

    @PostMapping(value = "/upload", consumes = { "multipart/form-data" })
    public ResponseEntity<Map<String, Object>> uploadLogFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "serverName", required = false) String serverName) {

        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Uploaded file is empty or missing"));
        }

        String targetServer = (serverName != null && !serverName.isBlank() && !"ALL".equalsIgnoreCase(serverName))
            ? serverName.trim()
            : detectServerFromFilename(file.getOriginalFilename());

        try {
            int count = logIngestionService.ingestMultipartFile(file, targetServer, true);
            Map<String, Object> res = new HashMap<>();
            res.put("message", "Successfully parsed & ingested " + count + " log entries for server " + targetServer);
            res.put("serverName", targetServer);
            res.put("logCount", count);
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", "Failed to ingest file: " + e.getMessage()));
        }
    }

    private String detectServerFromFilename(String filename) {
        if (filename == null) return "nib-superapp-srv01";
        String lower = filename.toLowerCase();
        if (lower.contains("superapp")) return "nib-superapp-srv01";
        if (lower.contains("wso2") || lower.contains("esb")) return "nib-wso2-esb01";
        if (lower.contains("t24") || lower.contains("core")) return "nib-t24-core01";
        if (lower.contains("ethswitch") || lower.contains("ips") || lower.contains("gw")) return "nib-ethswitch-gw01";
        return "nib-superapp-srv01";
    }
}
