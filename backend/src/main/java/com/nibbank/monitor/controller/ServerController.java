package com.nibbank.monitor.controller;

import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/servers")
@PreAuthorize("hasAuthority('LOGS_VIEW')")
@Tag(name = "Server Topology & Health", description = "Monitor core banking nodes, telemetry heartbeats, hardware utilization, and manual node status overrides.")
public class ServerController {

    private final ServerNodeRepository serverNodeRepository;
    private final LogEntryRepository logEntryRepository;
    private final org.springframework.context.ApplicationEventPublisher events;

    public ServerController(ServerNodeRepository serverNodeRepository,
                            LogEntryRepository logEntryRepository,
                            org.springframework.context.ApplicationEventPublisher events) {
        this.serverNodeRepository = serverNodeRepository;
        this.logEntryRepository = logEntryRepository;
        this.events = events;
    }

    /**
     * Node list with stored counters. Counters are incremented atomically by every ingestion chunk and
     * reconciled with the stored rows by {@code ServerStatsReconciler}, so listing nodes costs one query
     * instead of one COUNT over the logs table per node.
     */
    @Operation(summary = "List all server nodes", description = "Returns registered banking server nodes with current health status, IP, environment, format, and cached log counters.")
    @GetMapping
    public ResponseEntity<List<ServerNode>> getAllServers() {
        return ResponseEntity.ok(serverNodeRepository.findAllByOrderByCreatedAtAsc());
    }

    @Operation(summary = "Get server details by name", description = "Retrieves technical metadata, log format, environment, and heartbeat for a single banking node.")
    @GetMapping("/{name}")
    public ResponseEntity<ServerNode> getServerByName(@PathVariable String name) {
        return ResponseEntity.ok(findNode(name));
    }

    @Operation(summary = "Override server health status", description = "Manual override by operators to toggle server status between ONLINE, DEGRADED, and OFFLINE.")
    @PostMapping("/{name}/status")
    @PreAuthorize("hasAuthority('SERVERS_MANAGE')")
    public ResponseEntity<ServerNode> updateServerStatus(
            @PathVariable String name,
            @RequestBody(required = false) Map<String, String> body,
            org.springframework.security.core.Authentication authentication) {

        String newStatus = body == null ? null : body.get("status");
        if (newStatus == null || !java.util.Set.of("ONLINE", "DEGRADED", "OFFLINE").contains(newStatus)) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("Field 'status' must be one of: ONLINE, DEGRADED, OFFLINE");
        }
        ServerNode server = findNode(name);
        String previous = server.getStatus();
        server.setStatus(newStatus);
        server.setStatusSource("MANUAL"); // an operator's status is never changed automatically
        server.setLastHeartbeat(LocalDateTime.now());
        ServerNode saved = serverNodeRepository.save(server);
        securityAudit.info("SERVER_STATUS_OVERRIDDEN by={} server={} {}->{}", authentication.getName(), saved.getName(), previous, newStatus);
        return ResponseEntity.ok(saved);
    }

    @Operation(summary = "Server log count statistics", description = "Returns total log and error counters for a specific node.")
    @GetMapping("/{name}/stats")
    public ResponseEntity<Map<String, Object>> getServerStats(@PathVariable String name) {
        ServerNode server = findNode(name);
        Map<String, Object> stats = new HashMap<>();
        stats.put("server", server);
        stats.put("totalLogs", server.getTotalLogCount() == null ? 0L : server.getTotalLogCount());
        return ResponseEntity.ok(stats);
    }

    // ------------------------------------------------------------------ administration (ROLE_ADMIN)

    private static final java.util.Set<String> ENVIRONMENTS = java.util.Set.of("PRODUCTION", "DR", "UAT", "TEST");
    private static final java.util.Set<String> SERVER_TYPES = java.util.Set.of("CHANNEL_API", "ESB_MIDDLEWARE", "CORE_BANKING", "PAYMENT_GATEWAY", "OTHER");
    private static final java.util.Set<String> LOG_FORMATS = java.util.Set.of("PIPE_DELIMITED", "XML_BRACKETED", "STRUCTURED_TEXT", "STANDARD");
    private static final java.util.regex.Pattern IPV4 = java.util.regex.Pattern.compile(
        "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$");
    private static final java.util.regex.Pattern IPV6 = java.util.regex.Pattern.compile("^[0-9a-fA-F:]{2,39}$");
    private static final java.util.regex.Pattern HOSTNAME = java.util.regex.Pattern.compile(
        "^(?=.{1,45}$)([A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?)(\\.[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*$");
    private static final org.slf4j.Logger securityAudit = org.slf4j.LoggerFactory.getLogger("SECURITY_AUDIT");

    @Operation(summary = "Register new server node", description = "Admin endpoint to register a new banking server node into the monitoring topology.")
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<ServerNode> createServer(
            @jakarta.validation.Valid @RequestBody com.nibbank.monitor.controller.dto.AuthRequests.ServerNodeRequest request,
            org.springframework.security.core.Authentication authentication) {
        if (request.name() == null || request.name().isBlank()) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("Node name is required");
        }
        if (serverNodeRepository.findByName(request.name()).isPresent()) {
            throw com.nibbank.monitor.exception.ApiException.conflict("A server named " + request.name() + " already exists");
        }
        ServerNode node = new ServerNode(request.name(), request.displayName().trim(), validHost(request.ipAddress()),
            oneOf(request.environment(), ENVIRONMENTS, "environment"), "ONLINE",
            oneOf(request.serverType(), SERVER_TYPES, "serverType"), oneOf(request.logFormat(), LOG_FORMATS, "logFormat"),
            trimOrNull(request.description()));
        applyProfile(node, request);
        ServerNode saved = serverNodeRepository.save(node);
        securityAudit.info("SERVER_CREATED by={} server={}", authentication.getName(), saved.getName());
        events.publishEvent(new com.nibbank.monitor.service.watcher.NodeRegisteredEvent(saved.getName()));
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED).body(saved);
    }

    @Operation(summary = "Update server node configuration", description = "Admin endpoint to update node display name, IP, environment, format, or description.")
    @PutMapping("/{name}")
    @PreAuthorize("hasRole('ADMIN')")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<ServerNode> updateServer(
            @PathVariable String name,
            @jakarta.validation.Valid @RequestBody com.nibbank.monitor.controller.dto.AuthRequests.ServerNodeRequest request,
            org.springframework.security.core.Authentication authentication) {
        ServerNode node = findNode(name);
        node.setDisplayName(request.displayName().trim());
        node.setIpAddress(validHost(request.ipAddress()));
        node.setEnvironment(oneOf(request.environment(), ENVIRONMENTS, "environment"));
        node.setServerType(oneOf(request.serverType(), SERVER_TYPES, "serverType"));
        node.setLogFormat(oneOf(request.logFormat(), LOG_FORMATS, "logFormat"));
        node.setDescription(trimOrNull(request.description()));
        applyProfile(node, request);
        ServerNode saved = serverNodeRepository.save(node);
        securityAudit.info("SERVER_UPDATED by={} server={}", authentication.getName(), saved.getName());
        return ResponseEntity.ok(saved);
    }

    /** Only nodes without stored logs can be removed (logs keep their origin attribution). */
    @Operation(summary = "Delete server node", description = "Admin endpoint to remove an empty server node (nodes with existing logs cannot be deleted).")
    @DeleteMapping("/{name}")
    @PreAuthorize("hasRole('ADMIN')")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<Void> deleteServer(@PathVariable String name, org.springframework.security.core.Authentication authentication) {
        ServerNode node = findNode(name);
        if (logEntryRepository.existsByServerName(node.getName())) {
            throw com.nibbank.monitor.exception.ApiException.conflict(
                node.getName() + " still has stored log lines and cannot be deleted; mark it OFFLINE instead");
        }
        serverNodeRepository.delete(node);
        securityAudit.info("SERVER_DELETED by={} server={}", authentication.getName(), node.getName());
        return ResponseEntity.noContent().build();
    }

    /** Utilisation pushed by the node's metrics agent (see deploy/node-metrics-agent.sh). */
    @Operation(summary = "Push server hardware metrics", description = "Agent ingestion endpoint for CPU, memory, and disk utilization telemetry.")
    @PutMapping("/{name}/metrics")
    @PreAuthorize("hasAuthority('SERVERS_MANAGE')")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<ServerNode> updateMetrics(
            @PathVariable String name,
            @jakarta.validation.Valid @RequestBody com.nibbank.monitor.controller.dto.AuthRequests.MetricsRequest request) {
        if (request.cpuPercent() == null && request.memoryPercent() == null && request.diskPercent() == null) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("Provide at least one of cpuPercent, memoryPercent, diskPercent");
        }
        ServerNode node = findNode(name);
        if (request.cpuPercent() != null) node.setCpuPercent(round(request.cpuPercent()));
        if (request.memoryPercent() != null) node.setMemoryPercent(round(request.memoryPercent()));
        if (request.diskPercent() != null) node.setDiskPercent(round(request.diskPercent()));
        node.setMetricsUpdatedAt(LocalDateTime.now());
        node.setLastHeartbeat(LocalDateTime.now());
        return ResponseEntity.ok(serverNodeRepository.save(node));
    }

    private ServerNode findNode(String name) {
        return serverNodeRepository.findByName(name)
            .orElseThrow(() -> com.nibbank.monitor.exception.ApiException.notFound("Server not found"));
    }

    private static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private static String oneOf(String value, java.util.Set<String> allowed, String field) {
        String v = value == null ? "" : value.trim().toUpperCase(java.util.Locale.ROOT);
        if (!allowed.contains(v)) {
            throw com.nibbank.monitor.exception.ApiException.badRequest(
                "Invalid " + field + ". Allowed: " + String.join(", ", new java.util.TreeSet<>(allowed)));
        }
        return v;
    }

    private static String validHost(String host) {
        String h = host == null ? "" : host.trim();
        if (!(IPV4.matcher(h).matches() || (h.contains(":") && IPV6.matcher(h).matches()) || (!h.matches("^[0-9.]+$") && HOSTNAME.matcher(h).matches()))) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("ipAddress must be a valid IPv4/IPv6 address or hostname");
        }
        return h;
    }

    private static String trimOrNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** One glob: letters, digits, '.', '_', '-', '*', '?', '[', ']' — no path separators, no '**', no braces. */
    private static final java.util.regex.Pattern GLOB = java.util.regex.Pattern.compile("^[a-z0-9._\\-*?\\[\\]]{1,64}$");
    private static final java.util.Set<String> MIN_LEVELS = java.util.Set.of("INFO", "WARN");

    /** PUT semantics: the profile in the request replaces the stored one (absent fields clear it). */
    private static void applyProfile(ServerNode node, com.nibbank.monitor.controller.dto.AuthRequests.ServerNodeRequest request) {
        node.setPipelineOrder(request.pipelineOrder());
        node.setTerminalHop(Boolean.TRUE.equals(request.terminalHop()));
        node.setChannel(trimOrNull(request.channel()));
        node.setFileNamePatterns(normaliseGlobs(request.fileNamePatterns()));
        node.setTimeZone(validZone(request.timeZone()));
        String minLevel = trimOrNull(request.minLevel());
        node.setMinLevel(minLevel == null ? null : oneOf(minLevel, MIN_LEVELS, "minLevel"));
        node.setExpectedIntervalMinutes(request.expectedIntervalMinutes());
    }

    static String normaliseGlobs(String raw) {
        String value = trimOrNull(raw);
        if (value == null) {
            return null;
        }
        java.util.List<String> globs = java.util.Arrays.stream(value.toLowerCase(java.util.Locale.ROOT).split(","))
            .map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
        if (globs.size() > 5) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("fileNamePatterns allows at most 5 patterns");
        }
        for (String glob : globs) {
            if (!GLOB.matcher(glob).matches() || glob.contains("**")) {
                throw com.nibbank.monitor.exception.ApiException.badRequest("Invalid file-name pattern '" + com.nibbank.monitor.util.LogSanitizer.clean(glob)
                    + "': use letters, digits, '.', '_', '-', '*', '?' and [..] only (no paths)");
            }
        }
        return globs.isEmpty() ? null : String.join(",", globs);
    }

    private static String validZone(String raw) {
        String zone = trimOrNull(raw);
        if (zone == null) {
            return null;
        }
        try {
            return java.time.ZoneId.of(zone).getId();
        } catch (java.time.DateTimeException e) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("timeZone must be an IANA zone id such as Africa/Addis_Ababa");
        }
    }
}
