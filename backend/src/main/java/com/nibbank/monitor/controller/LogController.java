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
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(name = "Log Telemetry & Ingestion", description = "Query, filter, export, and ingest heterogeneous banking logs with PII masking and noise reduction.")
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
    private final com.nibbank.monitor.service.ingestion.IngestionJobService jobService;
    private final com.nibbank.monitor.service.TelemetryStatsService statsService;
    private final boolean simulationEnabled;

    @Value("${nib.export.max-rows:10000}")
    private int exportMaxRows = 10_000;

    /** /api/logs totals are exact up to this many rows (then reported as "N+", totalCapped=true). */
    @Value("${nib.logs.count-cap:10000}")
    private int countCap = 10_000;
    private final com.nibbank.monitor.service.TelemetryTrendService trendService;

    public LogController(LogEntryRepository logEntryRepository,
                         AlertEventRepository alertEventRepository,
                         ServerNodeRepository serverNodeRepository,
                         PiiAuditService piiAuditService,
                         LogIngestionService logIngestionService,
                         com.nibbank.monitor.service.TelemetryTrendService trendService,
                         com.nibbank.monitor.service.ingestion.IngestionJobService jobService,
                         com.nibbank.monitor.service.TelemetryStatsService statsService,
                         @Value("${nib.features.simulation-enabled:false}") boolean simulationEnabled) {
        this.trendService = trendService;
        this.jobService = jobService;
        this.statsService = statsService;
        this.logEntryRepository = logEntryRepository;
        this.alertEventRepository = alertEventRepository;
        this.serverNodeRepository = serverNodeRepository;
        this.piiAuditService = piiAuditService;
        this.logIngestionService = logIngestionService;
        this.simulationEnabled = simulationEnabled;
    }

    @Operation(summary = "Search and filter logs", description = "Query ingested banking logs with multi-field search, pagination, server filter, log level filter, and business transaction toggle.")
    @GetMapping
    @PreAuthorize("hasAuthority('LOGS_VIEW')")
    public ResponseEntity<Map<String, Object>> getLogs(
            @RequestParam(required = false) String serverName,
            @RequestParam(required = false) LogLevel logLevel,
            @RequestParam(required = false) Boolean isOnline,
            @RequestParam(required = false) Boolean businessOnly,
            @RequestParam(required = false) Boolean onlyTransactions,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String searchIn,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "timestamp") String sortBy,
            @RequestParam(defaultValue = "desc") String direction,
            Authentication authentication) {

        Pageable pageable = PageRequests.of(page, size, sortBy, direction, SORTABLE);

        Specification<LogEntry> spec = buildSpec(serverName, logLevel, isOnline, businessOnly, onlyTransactions, search,
            searchIn, authentication);

        LogEntryRepository.CappedPage pagedResult;
        try {
            pagedResult = logEntryRepository.findPageCapped(spec, pageable, countCap);
        } catch (org.springframework.dao.QueryTimeoutException | jakarta.persistence.QueryTimeoutException e) {
            // Protects the database from searches that would read most of the table (e.g. a very common word)
            throw new ApiException(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY, "SEARCH_TOO_BROAD",
                "This search matches too much data to sort in time. Add a node or level filter, or use a more specific term.");
        }
        List<LogEntryDTO> dtoList = pagedResult.content().stream()
            .map(e -> LogEntryDTO.fromEntity(e, true))
            .toList();

        Map<String, Object> response = new HashMap<>();
        response.put("logs", dtoList);
        response.put("currentPage", pagedResult.page());
        response.put("totalItems", pagedResult.totalItems());
        response.put("totalPages", pagedResult.totalPages());
        response.put("totalCapped", pagedResult.totalCapped());
        return ResponseEntity.ok(response);
    }

    /** Filter specification shared by the paged list and the CSV export (identical semantics). */
    private Specification<LogEntry> buildSpec(String serverName, LogLevel logLevel, Boolean isOnline,
                                              Boolean businessOnly, Boolean onlyTransactions, String search,
                                              String searchIn, Authentication authentication) {
        if (search != null && search.length() > MAX_SEARCH_LENGTH) {
            throw ApiException.badRequest("Search text must be at most " + MAX_SEARCH_LENGTH + " characters");
        }
        com.nibbank.monitor.persistence.LogSearch.Scope scope = com.nibbank.monitor.persistence.LogSearch.Scope.parse(searchIn);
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
            // FR-3.1 + FR-3.2: a real transaction carried out on a Nib 7000-series customer account
            spec = spec.and((root, query, cb) -> cb.and(
                cb.isNotNull(root.get("transactionId")),
                cb.notEqual(cb.trim(root.get("transactionId")), ""),
                cb.notEqual(cb.trim(root.get("transactionId")), "N/A"),
                cb.like(root.get("accountNumber"), com.nibbank.monitor.util.NibAccounts.LIKE_PATTERN)
            ));
        }
        if (search != null && !search.isBlank()) {
            com.nibbank.monitor.persistence.LogSearch.Plan plan = com.nibbank.monitor.persistence.LogSearch.plan(search, scope);
            if (plan.touchesCustomerData()) {
                // Looking telemetry up by a customer's account/phone is itself a PII access: keep a trail
                org.slf4j.LoggerFactory.getLogger("SECURITY_AUDIT").info("PII_LOOKUP user={} mode={} term={}",
                    authentication == null ? "unknown" : LogSanitizer.clean(authentication.getName()), plan.mode(),
                    LogSanitizer.clean(com.nibbank.monitor.util.PiiMasker.maskText(plan.term())));
            }
            spec = spec.and(com.nibbank.monitor.persistence.LogSearch.toSpecification(plan));
        }

        return spec;
    }

    /**
     * FR-5 telemetry export: RFC 4180 CSV with UTF-8 BOM, masked PII and spreadsheet formula-injection protection.
     * Capped at {@code nib.export.max-rows}; the {@code X-Export-Truncated} header reports capping. Every export is
     * recorded in the security audit log (data egress).
     */
    @Operation(summary = "Export logs to CSV", description = "Exports filtered logs adhering to RFC 4180 with UTF-8 BOM, formula-injection protection, and capped rows.")
    @GetMapping("/export")
    @PreAuthorize("hasAuthority('LOGS_EXPORT')")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(required = false) String serverName,
            @RequestParam(required = false) LogLevel logLevel,
            @RequestParam(required = false) Boolean isOnline,
            @RequestParam(required = false) Boolean businessOnly,
            @RequestParam(required = false) Boolean onlyTransactions,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String searchIn,
            Authentication authentication) {

        Specification<LogEntry> spec = buildSpec(serverName, logLevel, isOnline, businessOnly, onlyTransactions, search,
            searchIn, authentication);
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
            isOnline, businessOnly, LogSanitizer.clean(search == null ? null : com.nibbank.monitor.util.PiiMasker.maskText(search)));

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

    @Operation(summary = "Get single log entry", description = "Retrieves an atomic log entry by database ID with masked customer PII.")
    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('LOGS_VIEW')")
    public ResponseEntity<LogEntryDTO> getLogById(@PathVariable Long id) {
        return logEntryRepository.findById(id)
            .map(e -> ResponseEntity.ok(LogEntryDTO.fromEntity(e, true)))
            .orElseThrow(() -> ApiException.notFound("Log entry not found"));
    }

    /** FR-4.2 – FR-4.4: audited, justification-gated unmasking. */
    @Operation(summary = "Unmask customer PII", description = "Audited endpoint requiring PII_DECRYPT authority and mandatory justification to reveal raw account and phone numbers. Records access to immutable audit log.")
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

    @Operation(summary = "Log statistics summary", description = "Counts of stored log lines by level and by mode (online/historical) plus the number of unacknowledged alerts; cached for a few seconds.")
    @GetMapping("/stats")
    @PreAuthorize("hasAuthority('LOGS_VIEW')")
    public ResponseEntity<Map<String, Object>> getStats() {
        return ResponseEntity.ok(statsService.logStats());
    }

    /** Dashboard trend: log volume per hour (24h) or day (7d / 30d), split by level, zero-filled. */
    @Operation(summary = "Log volume time series", description = "Returns zero-filled time-series histogram buckets for dashboard trend charts.")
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
    @Operation(summary = "Simulate live banking transaction", description = "Pipeline self-test: injects a synthetic 3-hop payment (SuperApp -> WSO2 -> T24). Returns 404 unless nib.features.simulation-enabled is true (never in production).")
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

    /**
     * FR-1.2: multipart upload (≤ 50 MB, .log/.txt) attributed to a registered server node.
     * The file is spooled and queued; 202 returns the job to follow on {@code /api/ingestion/jobs/{id}}.
     * 409 DUPLICATE_FILE when the same file is already ingested/queued for the node, 503 INGESTION_QUEUE_FULL.
     */
    @Operation(summary = "Upload raw log file", description = "Multipart upload for offline .log/.txt files (up to 50MB) queued for asynchronous background ingestion into a specified server node.")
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
        com.nibbank.monitor.entity.ServerNode node = serverNodeRepository.findByName(targetServer)
            .orElseThrow(() -> ApiException.badRequest("Unknown server node: " + LogSanitizer.clean(targetServer)));

        com.nibbank.monitor.entity.IngestionJob job = jobService.submitUpload(file, node.getName(),
            node.getLogFormat() == null ? "STANDARD" : node.getLogFormat(), authentication.getName());

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("jobId", job.getId());
        res.put("status", job.getStatus().name());
        res.put("serverName", job.getServerName());
        res.put("fileName", job.getFileName());
        res.put("message", "File accepted for ingestion into " + job.getServerName() + " (job #" + job.getId() + ")");
        res.put("job", com.nibbank.monitor.controller.dto.IngestionJobDTO.from(job));
        return ResponseEntity.status(org.springframework.http.HttpStatus.ACCEPTED).body(res);
    }

    private String detectServerFromFilename(String lower) {
        if (lower.contains("superapp")) return "nib-superapp-srv01";
        if (lower.contains("wso2") || lower.contains("esb")) return "nib-wso2-esb01";
        if (lower.contains("t24") || lower.contains("core")) return "nib-t24-core01";
        if (lower.contains("ethswitch") || lower.contains("ips") || lower.contains("gw")) return "nib-ethswitch-gw01";
        return "nib-superapp-srv01";
    }
}
