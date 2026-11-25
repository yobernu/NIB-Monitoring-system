package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.AlertDTO;
import com.nibbank.monitor.controller.dto.CreateIncidentRequest;
import com.nibbank.monitor.controller.dto.IncidentDTO;
import com.nibbank.monitor.controller.dto.IncidentDetailResponse;
import com.nibbank.monitor.controller.dto.LogEntryDTO;
import com.nibbank.monitor.controller.dto.TransactionTraceDTO;
import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.Incident;
import com.nibbank.monitor.entity.User;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.AlertEventRepository;
import com.nibbank.monitor.repository.IncidentRepository;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.TransactionTraceRepository;
import com.nibbank.monitor.repository.UserRepository;
import com.nibbank.monitor.security.UserAuthorities;
import com.nibbank.monitor.util.LogSanitizer;
import com.nibbank.monitor.util.PageRequests;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * FR-6.4 incident workflow (ALERTS_MANAGE).
 * Status lifecycle: OPEN → INVESTIGATING → RESOLVED → CLOSED; RESOLVED may be reopened; CLOSED is terminal.
 * An alert can be escalated to at most one incident.
 */
@RestController
@RequestMapping("/api/incidents")
@PreAuthorize("hasAuthority('ALERTS_MANAGE')")
@Tag(name = "ITIL Incident Management", description = "Track, escalate, assign, and resolve operational banking incidents with full audit notes.")
public class IncidentController {

    private static final Logger audit = LoggerFactory.getLogger("SECURITY_AUDIT");
    private static final Set<String> STATUSES = Set.of("OPEN", "INVESTIGATING", "RESOLVED", "CLOSED");
    private static final Set<String> SEVERITIES = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");
    private static final int MAX_NOTE = 2000;
    private static final int MAX_SUMMARY = 4000;
    private static final DateTimeFormatter NOTE_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final IncidentRepository incidentRepository;
    private final AlertEventRepository alertEventRepository;
    private final TransactionTraceRepository transactionTraceRepository;
    private final LogEntryRepository logEntryRepository;
    private final UserRepository userRepository;

    public IncidentController(IncidentRepository incidentRepository,
                              AlertEventRepository alertEventRepository,
                              TransactionTraceRepository transactionTraceRepository,
                              LogEntryRepository logEntryRepository,
                              UserRepository userRepository) {
        this.incidentRepository = incidentRepository;
        this.alertEventRepository = alertEventRepository;
        this.transactionTraceRepository = transactionTraceRepository;
        this.logEntryRepository = logEntryRepository;
        this.userRepository = userRepository;
    }

    @Operation(summary = "Search and list ITIL incidents", description = "Paginated list of operational incident tickets with status, severity, server, and free-text search.")
    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getIncidents(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String server,
            @RequestParam(required = false) String search) {

        Specification<Incident> spec = Specification.where(null);
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status.trim())) {
            String s = requireOneOf(status, STATUSES, "status");
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), s));
        }
        if (severity != null && !severity.isBlank() && !"ALL".equalsIgnoreCase(severity.trim())) {
            String sev = requireOneOf(severity, SEVERITIES, "severity");
            spec = spec.and((root, q, cb) -> cb.equal(root.get("severity"), sev));
        }
        if (server != null && !server.isBlank() && !"ALL".equalsIgnoreCase(server.trim())) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("serverName"), server.trim()));
        }
        if (search != null && !search.isBlank()) {
            if (search.length() > 200) {
                throw ApiException.badRequest("Search text must be at most 200 characters");
            }
            String pattern = "%" + com.nibbank.monitor.persistence.LogSearch.escapeLike(search.trim().toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((root, q, cb) -> cb.or(
                cb.like(cb.lower(root.get("title")), pattern, '\\'),
                cb.like(cb.lower(root.get("transactionId")), pattern, '\\'),
                cb.like(cb.lower(root.get("assignedTo")), pattern, '\\')));
        }

        Page<Incident> result = incidentRepository.findAll(spec,
            PageRequests.of(page, size, Sort.by(Sort.Direction.DESC, "updatedAt").and(Sort.by(Sort.Direction.DESC, "id"))));
        Map<String, Object> body = new HashMap<>();
        body.put("incidents", result.getContent().stream().map(IncidentDTO::from).toList());
        body.put("currentPage", result.getNumber());
        body.put("totalItems", result.getTotalElements());
        body.put("totalPages", result.getTotalPages());
        return ResponseEntity.ok(body);
    }

    @Operation(summary = "Incident ticket counts", description = "Summary breakdown of open, investigating, resolved, closed, critical, and high incidents.")
    @GetMapping("/summary")
    public ResponseEntity<Map<String, Object>> getIncidentSummary() {
        Map<String, Object> summary = new HashMap<>();
        summary.put("open", incidentRepository.countByStatus("OPEN"));
        summary.put("investigating", incidentRepository.countByStatus("INVESTIGATING"));
        summary.put("resolved", incidentRepository.countByStatus("RESOLVED"));
        summary.put("closed", incidentRepository.countByStatus("CLOSED"));
        summary.put("critical", incidentRepository.countBySeverity("CRITICAL"));
        summary.put("high", incidentRepository.countBySeverity("HIGH"));
        return ResponseEntity.ok(summary);
    }

    /** People an incident may be assigned to: enabled accounts holding ALERTS_MANAGE. */
    @Operation(summary = "List eligible incident assignees", description = "Returns active staff members who hold ALERTS_MANAGE rights and can be assigned incidents.")
    @GetMapping("/assignees")
    @Transactional(readOnly = true)
    public ResponseEntity<List<Map<String, String>>> getAssignees() {
        List<Map<String, String>> list = userRepository.findAll().stream()
            .filter(this::canOwnIncidents)
            .sorted(Comparator.comparing(User::getFullName, String.CASE_INSENSITIVE_ORDER))
            .map(u -> Map.of("username", u.getUsername(), "fullName", u.getFullName()))
            .toList();
        return ResponseEntity.ok(list);
    }

    @Operation(summary = "Get full incident detail", description = "Retrieves incident data along with linked alert, correlated transaction, and underlying server logs.")
    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<IncidentDetailResponse> getIncidentDetail(@PathVariable Long id) {
        Incident incident = find(id);
        AlertEvent relatedAlert = incident.getAlertId() == null ? null
            : alertEventRepository.findById(incident.getAlertId()).orElse(null);
        List<LogEntryDTO> relatedLogs = new ArrayList<>();
        TransactionTraceDTO relatedTransaction = null;
        if (incident.getTransactionId() != null && !incident.getTransactionId().isBlank()) {
            relatedTransaction = transactionTraceRepository.findByTransactionId(incident.getTransactionId())
                .map(TransactionTraceDTO::from).orElse(null);
            logEntryRepository.findByTransactionIdOrderByTimestampAsc(incident.getTransactionId())
                .forEach(l -> relatedLogs.add(LogEntryDTO.fromEntity(l, true)));
        }
        return ResponseEntity.ok(new IncidentDetailResponse(IncidentDTO.from(incident), AlertDTO.from(relatedAlert),
            relatedTransaction, relatedLogs));
    }

    @Operation(summary = "Create or escalate incident", description = "Creates a new incident ticket or escalates an existing alert with investigation notes and severity.")
    @PostMapping
    @Transactional
    public ResponseEntity<IncidentDTO> createIncident(@RequestBody CreateIncidentRequest request, Authentication authentication) {
        String operator = authentication.getName();
        String serverName = trimToNull(request.getServerName());
        String summary = trimToNull(request.getSummary());
        if (serverName == null) {
            throw ApiException.badRequest("Server name is required");
        }
        if (summary == null) {
            throw ApiException.badRequest("Summary is required");
        }
        if (summary.length() > MAX_SUMMARY) {
            throw ApiException.badRequest("Summary must be at most " + MAX_SUMMARY + " characters");
        }
        String severity = request.getSeverity() == null || request.getSeverity().isBlank()
            ? "HIGH" : requireOneOf(request.getSeverity(), SEVERITIES, "severity");
        String service = trimToNull(request.getServiceName()) != null ? request.getServiceName().trim() : "BankingService";

        AlertEvent alert = null;
        if (request.getAlertId() != null) {
            alert = alertEventRepository.findById(request.getAlertId())
                .orElseThrow(() -> ApiException.badRequest("Alert not found"));
            if (alert.getIncidentId() != null) {
                throw ApiException.conflict("Alert already escalated to incident #" + alert.getIncidentId());
            }
        }

        Incident incident = new Incident(limit(serverName, 100), limit(service, 100), severity, summary);
        String title = trimToNull(request.getTitle());
        if (title != null) {
            incident.setTitle(limit(title, 255));
        }
        incident.setAlertId(request.getAlertId());
        incident.setTransactionId(limit(trimToNull(request.getTransactionId()), 100));
        String assignee = trimToNull(request.getAssignedTo());
        incident.setAssignedTo(assignee == null ? operator : requireAssignee(assignee));
        String notes = trimToNull(request.getInvestigationNotes());
        if (notes != null) {
            incident.setInvestigationNotes(noteLine(operator, requireNote(notes)));
        }
        Incident saved = incidentRepository.save(incident);

        if (alert != null) {
            alert.setIncidentId(saved.getId());
            if (!Boolean.TRUE.equals(alert.getAcknowledged())) {
                alert.setAcknowledged(true);
                alert.setAcknowledgedBy(operator);
                alert.setAcknowledgedAt(LocalDateTime.now());
            }
            alertEventRepository.save(alert);
        }
        audit.info("INCIDENT_CREATED by={} id={} alert={}", LogSanitizer.clean(operator), saved.getId(), request.getAlertId());
        return ResponseEntity.status(HttpStatus.CREATED).body(IncidentDTO.from(saved));
    }

    /**
     * SDD §4 lifecycle: OPEN ↔ INVESTIGATING, OPEN/INVESTIGATING → RESOLVED, RESOLVED → OPEN (reopen) or CLOSED.
     * CLOSED is terminal. Anything else is rejected with 409.
     */
    static final java.util.Map<String, java.util.Set<String>> TRANSITIONS = java.util.Map.of(
        "OPEN", new java.util.TreeSet<>(java.util.Set.of("INVESTIGATING", "RESOLVED")),
        "INVESTIGATING", new java.util.TreeSet<>(java.util.Set.of("OPEN", "RESOLVED")),
        "RESOLVED", new java.util.TreeSet<>(java.util.Set.of("OPEN", "CLOSED")),
        "CLOSED", java.util.Set.of());

    @Operation(summary = "Update incident lifecycle status", description = "OPEN <-> INVESTIGATING, OPEN/INVESTIGATING -> RESOLVED, RESOLVED -> OPEN (reopen) or CLOSED; CLOSED is terminal. Other transitions return 409.")
    @PutMapping("/{id}/status")
    @Transactional
    public ResponseEntity<IncidentDTO> updateStatus(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body,
                                                    Authentication authentication) {
        String requested = body == null ? null : body.get("status");
        if (requested == null || requested.isBlank()) {
            throw ApiException.badRequest("Field 'status' is required");
        }
        String newStatus = requireOneOf(requested, STATUSES, "status");
        Incident incident = find(id);
        String current = incident.getStatus() == null ? "OPEN" : incident.getStatus().toUpperCase(Locale.ROOT);
        if ("CLOSED".equals(current)) {
            throw ApiException.conflict("Incident #" + id + " is closed and can no longer change");
        }
        if (current.equals(newStatus)) {
            throw ApiException.conflict("Incident #" + id + " is already " + current);
        }
        if (!TRANSITIONS.getOrDefault(current, java.util.Set.of()).contains(newStatus)) {
            throw ApiException.conflict("Incident #" + id + " cannot go from " + current + " to " + newStatus
                + "; allowed: " + String.join(", ", TRANSITIONS.getOrDefault(current, java.util.Set.of())));
        }
        incident.setStatus(newStatus);
        incident.setUpdatedAt(LocalDateTime.now());
        if ("RESOLVED".equals(newStatus) || "CLOSED".equals(newStatus)) {
            incident.setResolvedBy(authentication.getName());
            incident.setResolvedAt(LocalDateTime.now());
        } else if ("RESOLVED".equals(current)) {
            // reopened
            incident.setResolvedBy(null);
            incident.setResolvedAt(null);
        }
        audit.info("INCIDENT_STATUS by={} id={} {}->{}", LogSanitizer.clean(authentication.getName()), id, current, newStatus);
        return ResponseEntity.ok(IncidentDTO.from(incidentRepository.save(incident)));
    }

    @Operation(summary = "Assign incident to engineer", description = "Assigns the incident ticket to a specific active staff member with ALERTS_MANAGE rights.")
    @PutMapping("/{id}/assign")
    @Transactional
    public ResponseEntity<IncidentDTO> assignIncident(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body,
                                                      Authentication authentication) {
        Incident incident = find(id);
        if ("CLOSED".equalsIgnoreCase(incident.getStatus())) {
            throw ApiException.conflict("Incident #" + id + " is closed and can no longer change");
        }
        String assignee = trimToNull(body == null ? null : body.get("assignedTo"));
        incident.setAssignedTo(assignee == null ? null : requireAssignee(assignee));
        incident.setUpdatedAt(LocalDateTime.now());
        audit.info("INCIDENT_ASSIGNED by={} id={} to={}", LogSanitizer.clean(authentication.getName()), id, LogSanitizer.clean(assignee));
        return ResponseEntity.ok(IncidentDTO.from(incidentRepository.save(incident)));
    }

    @Operation(summary = "Append investigation note", description = "Chronologically appends an investigation audit note with timestamp and operator attribution.")
    @PostMapping("/{id}/notes")
    @Transactional
    public ResponseEntity<IncidentDTO> appendNote(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body,
                                                  Authentication authentication) {
        String note = requireNote(body == null ? null : body.get("note"));
        Incident incident = find(id);
        if ("CLOSED".equalsIgnoreCase(incident.getStatus())) {
            throw ApiException.conflict("Incident #" + id + " is closed and can no longer change");
        }
        String current = incident.getInvestigationNotes() == null ? "" : incident.getInvestigationNotes();
        String line = noteLine(authentication.getName(), note);
        incident.setInvestigationNotes(current.isEmpty() ? line : current + "\n" + line);
        incident.setUpdatedAt(LocalDateTime.now());
        Incident saved = incidentRepository.save(incident);
        audit.info("INCIDENT_NOTE_ADDED by={} id={} chars={}", LogSanitizer.clean(authentication.getName()), id, note.length());
        return ResponseEntity.ok(IncidentDTO.from(saved));
    }

    // ------------------------------------------------------------------ helpers

    private Incident find(Long id) {
        return incidentRepository.findById(id).orElseThrow(() -> ApiException.notFound("Incident not found"));
    }

    private boolean canOwnIncidents(User u) {
        return Boolean.TRUE.equals(u.getEnabled()) && u.getDeletedAt() == null
            && UserAuthorities.of(u).stream().anyMatch(a -> "ALERTS_MANAGE".equals(a.getAuthority()));
    }

    private String requireAssignee(String username) {
        return userRepository.findByUsername(username)
            .filter(this::canOwnIncidents)
            .map(User::getUsername)
            .orElseThrow(() -> ApiException.badRequest("Assignee must be an active user with alert-management rights"));
    }

    private static String requireNote(String note) {
        String n = trimToNull(note);
        if (n == null) {
            throw ApiException.badRequest("Note text is required");
        }
        if (n.length() > MAX_NOTE) {
            throw ApiException.badRequest("Note must be at most " + MAX_NOTE + " characters");
        }
        return n.replaceAll("[\\r\\n]+", " ");
    }

    private static String noteLine(String operator, String note) {
        return "[" + LocalDateTime.now().format(NOTE_TS) + " - " + operator + "] " + note;
    }

    private static String requireOneOf(String value, Set<String> allowed, String field) {
        String v = value.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(v)) {
            throw ApiException.badRequest("Invalid " + field + ". Allowed: " + String.join(", ", new TreeSet<>(allowed)));
        }
        return v;
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String limit(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
