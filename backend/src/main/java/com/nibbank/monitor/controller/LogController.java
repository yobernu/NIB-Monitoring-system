package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.AuthRequests.UnmaskRequest;
import com.nibbank.monitor.controller.dto.LogEntryDTO;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.AlertEventRepository;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.LogIngestionService;
import com.nibbank.monitor.service.PiiAuditService;
import com.nibbank.monitor.util.LogSanitizer;
import com.nibbank.monitor.util.PageRequests;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

@RestController
@RequestMapping("/api/logs")
public class LogController {

    private static final Logger log = LoggerFactory.getLogger(LogController.class);
    private static final Set<String> SORTABLE = Set.of("timestamp", "logLevel", "serverName", "serviceName", "transactionId", "id");
    private static final Set<String> UPLOAD_EXTENSIONS = Set.of(".log", ".txt");
    private static final int MAX_SEARCH_LENGTH = 200;
    private static final DateTimeFormatter LOG_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private final LogEntryRepository logEntryRepository;
    private final AlertEventRepository alertEventRepository;
    private final ServerNodeRepository serverNodeRepository;
    private final PiiAuditService piiAuditService;
    private final LogIngestionService logIngestionService;
    private final boolean simulationEnabled;

    @Value("${nib.export.max-rows:10000}")
    private int exportMaxRows = 10_000;
    private final com.nibbank.monitor.service.TelemetryTrendService trendService;

    public LogController(LogEntryRepository logEntryRepository,
                         AlertEventRepository alertEventRepository,
                         ServerNodeRepository serverNodeRepository,
                         PiiAuditService piiAuditService,
                         LogIngestionService logIngestionService,
                         com.nibbank.monitor.service.TelemetryTrendService trendService,
                         @Value("${nib.features.simulation-enabled:false}") boolean simulationEnabled) {
        this.trendService = trendService;
        this.logEntryRepository = logEntryRepository;
        this.alertEventRepository = alertEventRepository;
        this.serverNodeRepository = serverNodeRepository;
        this.piiAuditService = piiAuditService;
        this.logIngestionService = logIngestionService;
        this.simulationEnabled = simulationEnabled;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('LOGS_VIEW')")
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

        Pageable pageable = PageRequests.of(page, size, sortBy, direction, SORTABLE);

        Specification<LogEntry> spec = buildSpec(serverName, logLevel, isOnline, businessOnly, onlyTransactions, search);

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

    /** Filter specification shared by the paged list and the CSV export (identical semantics). */
    private Specification<LogEntry> buildSpec(String serverName, LogLevel logLevel, Boolean isOnline,
                                              Boolean businessOnly, Boolean onlyTransactions, String search) {
        if (search != null && search.length() > MAX_SEARCH_LENGTH) {
            throw ApiException.badRequest("Search text must be at most " + MAX_SEARCH_LENGTH + " characters");
        }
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
        boolean filterBusinessOnly = Boolean.TRUE.equals(businessOnly) || Boolean.TRUE.equals(onlyTransactions);
        if (filterBusinessOnly) {
            spec = spec.and((root, query, cb) -> cb.and(
                cb.isNotNull(root.get("transactionId")),
                cb.notEqual(cb.trim(root.get("transactionId")), ""),
                cb.notEqual(cb.trim(root.get("transactionId")), "N/A")
            ));
        }
        if (search != null && !search.isBlank()) {
            String pattern = "%" + escapeLike(search.trim().toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("message")), pattern, '\\'),
                cb.like(cb.lower(root.get("serviceName")), pattern, '\\'),
                cb.like(cb.lower(root.get("transactionId")), pattern, '\\'),
                cb.like(cb.lower(root.get("accountNumber")), pattern, '\\'),
                cb.like(cb.lower(root.get("phoneNumber")), pattern, '\\')
            ));
        }

        return spec;
    }

    /**
     * FR-5 telemetry export: RFC 4180 CSV with UTF-8 BOM, masked PII and spreadsheet formula-injection protection.
     * Capped at {@code nib.export.max-rows}; the {@code X-Export-Truncated} header reports capping. Every export is
     * recorded in the security audit log (data egress).
     */
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('LOGS_EXPORT')")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(required = false) String serverName,
            @RequestParam(required = false) LogLevel logLevel,
            @RequestParam(required = false) Boolean isOnline,
            @RequestParam(required = false) Boolean businessOnly,
            @RequestParam(required = false) Boolean onlyTransactions,
            @RequestParam(required = false) String search,
            Authentication authentication) {

        Specification<LogEntry> spec = buildSpec(serverName, logLevel, isOnline, businessOnly, onlyTransactions, search);
        StringBuilder csv = new StringBuilder(64 * 1024);
        csv.append('\uFEFF');
        csv.append("Timestamp,Level,Source,Service,Transaction ID,Customer Info (PII),Status,Message\r\n");

        int written = 0;
        boolean truncated = false;
        int pageNo = 0;
        final int chunk = 500;
        while (true) {
            Page<LogEntry> pageResult = logEntryRepository.findAll(spec,
                org.springframework.data.domain.PageRequest.of(pageNo, chunk, org.springframework.data.domain.Sort.by(
                    org.springframework.data.domain.Sort.Direction.DESC, "timestamp").and(org.springframework.data.domain.Sort.by("id"))));
            for (LogEntry entry : pageResult.getContent()) {
                if (written >= exportMaxRows) {
                    truncated = true;
                    break;
                }
                LogEntryDTO d = LogEntryDTO.fromEntity(entry, true);
                String customer = java.util.stream.Stream.of(
                        d.getAccountNumber() == null ? null : "Acc: " + d.getAccountNumber(),
                        d.getPhoneNumber() == null ? null : "Ph: " + d.getPhoneNumber())
                    .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.joining(" / "));
                csv.append(csvCell(d.getTimestamp() == null ? "" : d.getTimestamp().toString().replace('T', ' '))).append(',')
                    .append(csvCell(d.getLogLevel() == null ? "" : d.getLogLevel().name())).append(',')
                    .append(csvCell(d.getServerName())).append(',')
                    .append(csvCell(d.getServiceName())).append(',')
                    .append(csvCell(d.getTransactionId())).append(',')
                    .append(csvCell(customer.isEmpty() ? "Masked/None" : customer)).append(',')
                    .append(csvCell(Boolean.TRUE.equals(d.getIsOnline()) ? "Online" : "Historical")).append(',')
                    .append(csvCell(d.getMessage()))
                    .append("\r\n");
                written++;
            }
            if (truncated || !pageResult.hasNext()) {
                break;
            }
            pageNo++;
        }

        log.info("CSV export by {}: {} rows{}", LogSanitizer.clean(authentication.getName()), written, truncated ? " (truncated)" : "");
        org.slf4j.LoggerFactory.getLogger("SECURITY_AUDIT").info(
            "LOGS_EXPORTED user={} rows={} truncated={} server={} level={} online={} businessOnly={} search={}",
            LogSanitizer.clean(authentication.getName()), written, truncated, LogSanitizer.clean(serverName), logLevel,
            isOnline, businessOnly, LogSanitizer.clean(search));

        return ResponseEntity.ok()
            .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"nib_monitor_logs.csv\"")
            .header("X-Export-Truncated", String.valueOf(truncated))
            .header("X-Export-Rows", String.valueOf(written))
            .header(org.springframework.http.HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, "X-Export-Truncated, X-Export-Rows, Content-Disposition")
            .contentType(org.springframework.http.MediaType.parseMediaType("text/csv; charset=UTF-8"))
            .body(csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** RFC 4180 cell; values that a spreadsheet would execute (=, +, -, @, tab, CR) are prefixed with a quote. */
    static String csvCell(String value) {
        String v = value == null ? "" : value.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ');
        if (!v.isEmpty() && "=+-@\t".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('LOGS_VIEW')")
    public ResponseEntity<LogEntryDTO> getLogById(@PathVariable Long id) {
        return logEntryRepository.findById(id)
            .map(e -> ResponseEntity.ok(LogEntryDTO.fromEntity(e, true)))
            .orElseThrow(() -> ApiException.notFound("Log entry not found"));
    }

    /** FR-4.2 – FR-4.4: audited, justification-gated unmasking. */
    @PostMapping("/{id}/unmask")
    @PreAuthorize("hasAuthority('PII_DECRYPT')")
    public ResponseEntity<Map<String, String>> unmaskCustomerPii(
            @PathVariable Long id,
            @Valid @RequestBody UnmaskRequest requestBody,
            Authentication authentication,
            HttpServletRequest request) {
        Map<String, String> unmasked = piiAuditService.unmaskLogPii(
            id, authentication.getName(), requestBody.justification(), request.getRemoteAddr());
        return ResponseEntity.ok(unmasked);
    }

    @GetMapping("/stats")
    @PreAuthorize("hasAuthority('LOGS_VIEW')")
    public ResponseEntity<Map<String, Object>> getStats() {
        Map<String, Object> stats = new HashMap<>();
        stats.put("totalLogs", logEntryRepository.count());
        stats.put("infoCount", logEntryRepository.countByLogLevel(LogLevel.INFO));
        stats.put("warnCount", logEntryRepository.countByLogLevel(LogLevel.WARN));
        stats.put("errorCount", logEntryRepository.countByLogLevel(LogLevel.ERROR));
        stats.put("criticalCount", logEntryRepository.countByLogLevel(LogLevel.CRITICAL));
        stats.put("onlineCount", logEntryRepository.countByIsOnline(true));
        stats.put("historicalCount", logEntryRepository.countByIsOnline(false));
        stats.put("activeAlerts", alertEventRepository.countByAcknowledgedFalse());
        return ResponseEntity.ok(stats);
    }

    /** Dashboard trend: log volume per hour (24h) or day (7d / 30d), split by level, zero-filled. */
    @GetMapping("/stats/timeseries")
    @PreAuthorize("hasAuthority('LOGS_VIEW')")
    public ResponseEntity<com.nibbank.monitor.service.TelemetryTrendService.Series<com.nibbank.monitor.service.TelemetryTrendService.LogPoint>> getLogTimeseries(
            @RequestParam(defaultValue = "24h") String range) {
        return ResponseEntity.ok(trendService.logVolume(com.nibbank.monitor.service.TelemetryTrendService.Range.parse(range)));
    }

    /**
     * FR-7.3 pipeline self-test. Injects synthetic telemetry, so it is disabled unless
     * {@code nib.features.simulation-enabled=true} and requires SERVERS_MANAGE.
     */
    @PostMapping("/simulate")
    @PreAuthorize("hasAuthority('SERVERS_MANAGE')")
    public ResponseEntity<Map<String, Object>> simulateLiveLogStream(Authentication authentication) {
        if (!simulationEnabled) {
            throw ApiException.notFound("Live simulation is disabled on this deployment");
        }
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        String txId = "TX-LIVE-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String phone = "+2519" + String.format("%08d", rnd.nextInt(100_000_000));
        String acc = "7000" + String.format("%08d", rnd.nextInt(100_000_000));

        String superappLine = String.format("%s | INFO | nib-superapp-srv01 | LiveTransferService | %s | %s | %s | 750.00 | Real-time live customer payment initiated",
            LocalDateTime.now().format(LOG_TS), txId, phone, acc);
        logIngestionService.ingestLogLine(superappLine, "PIPE_DELIMITED", "nib-superapp-srv01", true);

        String wso2Line = String.format("[%s] [INFO] [nib-wso2-esb01] [LiveMediator] <TransactionId>%s</TransactionId><PhoneNumber>%s</PhoneNumber><SenderAccount>%s</SenderAccount><Amount>750.00</Amount><Message>Payment routed to T24 core successfully</Message>",
            LocalDateTime.now().format(LOG_TS), txId, phone, acc);
        logIngestionService.ingestLogLine(wso2Line, "XML_BRACKETED", "nib-wso2-esb01", true);

        String t24Line = String.format("%s [INFO] nib-t24-core01 T24LivePosting: %s Account %s debited 750.00 ETB ledger updated",
            LocalDateTime.now().format(LOG_TS), txId, acc);
        logIngestionService.ingestLogLine(t24Line, "STANDARD", "nib-t24-core01", true);

        log.info("Simulation transaction {} injected by {}", txId, LogSanitizer.clean(authentication.getName()));
        Map<String, Object> res = new HashMap<>();
        res.put("message", "Simulated live multi-hop transaction ingested into Online mode");
        res.put("transactionId", txId);
        return ResponseEntity.ok(res);
    }

    /** FR-1.2: multipart ingestion (≤ 50 MB, .log/.txt) attributed to a registered server node. */
    @PostMapping(value = "/upload", consumes = { "multipart/form-data" })
    @PreAuthorize("hasAuthority('SERVERS_MANAGE')")
    public ResponseEntity<Map<String, Object>> uploadLogFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "serverName", required = false) String serverName,
            Authentication authentication) {

        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("Uploaded file is empty or missing");
        }
        String originalName = file.getOriginalFilename();
        String lowerName = originalName == null ? "" : originalName.toLowerCase(Locale.ROOT);
        if (UPLOAD_EXTENSIONS.stream().noneMatch(lowerName::endsWith)) {
            throw ApiException.badRequest("Only .log and .txt files can be uploaded");
        }

        String targetServer = (serverName != null && !serverName.isBlank() && !"ALL".equalsIgnoreCase(serverName.trim()))
            ? serverName.trim()
            : detectServerFromFilename(lowerName);
        if (serverNodeRepository.findByName(targetServer).isEmpty()) {
            throw ApiException.badRequest("Unknown server node: " + LogSanitizer.clean(targetServer));
        }

        int count = logIngestionService.ingestMultipartFile(file, targetServer, true);
        log.info("Upload of '{}' to {} by {}: {} entries", LogSanitizer.clean(originalName), targetServer,
            LogSanitizer.clean(authentication.getName()), count);

        Map<String, Object> res = new HashMap<>();
        res.put("message", "Successfully parsed & ingested " + count + " log entries for server " + targetServer);
        res.put("serverName", targetServer);
        res.put("logCount", count);
        return ResponseEntity.ok(res);
    }

    static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private String detectServerFromFilename(String lower) {
        if (lower.contains("superapp")) return "nib-superapp-srv01";
        if (lower.contains("wso2") || lower.contains("esb")) return "nib-wso2-esb01";
        if (lower.contains("t24") || lower.contains("core")) return "nib-t24-core01";
        if (lower.contains("ethswitch") || lower.contains("ips") || lower.contains("gw")) return "nib-ethswitch-gw01";
        return "nib-superapp-srv01";
    }
}
