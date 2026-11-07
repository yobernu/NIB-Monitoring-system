package com.nibbank.monitor.controller;

import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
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
public class ServerController {

    private final ServerNodeRepository serverNodeRepository;
    private final LogEntryRepository logEntryRepository;

    public ServerController(ServerNodeRepository serverNodeRepository,
                            LogEntryRepository logEntryRepository) {
        this.serverNodeRepository = serverNodeRepository;
        this.logEntryRepository = logEntryRepository;
    }

    @GetMapping
    public ResponseEntity<List<ServerNode>> getAllServers() {
        List<ServerNode> servers = serverNodeRepository.findAllByOrderByCreatedAtAsc();
        // Dynamically ensure counts are fresh
        for (ServerNode s : servers) {
            long total = logEntryRepository.countByServerName(s.getName());
            s.setTotalLogCount(total);
        }
        return ResponseEntity.ok(servers);
    }

    @GetMapping("/{name}")
    public ResponseEntity<ServerNode> getServerByName(@PathVariable String name) {
        return serverNodeRepository.findByName(name)
            .map(server -> {
                server.setTotalLogCount(logEntryRepository.countByServerName(server.getName()));
                return ResponseEntity.ok(server);
            })
            .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{name}/status")
    @PreAuthorize("hasAuthority('SERVERS_MANAGE')")
    public ResponseEntity<ServerNode> updateServerStatus(
            @PathVariable String name,
            @RequestBody Map<String, String> body) {

        String newStatus = body.get("status");
        if (newStatus == null || (!newStatus.equals("ONLINE") && !newStatus.equals("DEGRADED") && !newStatus.equals("OFFLINE"))) {
            return ResponseEntity.badRequest().build();
        }

        return serverNodeRepository.findByName(name)
            .map(server -> {
                server.setStatus(newStatus);
                server.setLastHeartbeat(LocalDateTime.now());
                return ResponseEntity.ok(serverNodeRepository.save(server));
            })
            .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/{name}/stats")
    public ResponseEntity<Map<String, Object>> getServerStats(@PathVariable String name) {
        return serverNodeRepository.findByName(name)
            .map(server -> {
                long total = logEntryRepository.countByServerName(name);
                Map<String, Object> stats = new HashMap<>();
                stats.put("server", server);
                stats.put("totalLogs", total);
                return ResponseEntity.ok(stats);
            })
            .orElse(ResponseEntity.notFound().build());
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
        ServerNode saved = serverNodeRepository.save(node);
        securityAudit.info("SERVER_CREATED by={} server={}", authentication.getName(), saved.getName());
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED).body(saved);
    }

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
        ServerNode saved = serverNodeRepository.save(node);
        securityAudit.info("SERVER_UPDATED by={} server={}", authentication.getName(), saved.getName());
        return ResponseEntity.ok(saved);
    }

    /** Only nodes without stored logs can be removed (logs keep their origin attribution). */
    @DeleteMapping("/{name}")
    @PreAuthorize("hasRole('ADMIN')")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<Void> deleteServer(@PathVariable String name, org.springframework.security.core.Authentication authentication) {
        ServerNode node = findNode(name);
        long logs = logEntryRepository.countByServerName(node.getName());
        if (logs > 0) {
            throw com.nibbank.monitor.exception.ApiException.conflict(
                node.getName() + " still has " + logs + " stored log line(s) and cannot be deleted; mark it OFFLINE instead");
        }
        serverNodeRepository.delete(node);
        securityAudit.info("SERVER_DELETED by={} server={}", authentication.getName(), node.getName());
        return ResponseEntity.noContent().build();
    }

    /** Utilisation pushed by the node's metrics agent (see deploy/node-metrics-agent.sh). */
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
}
