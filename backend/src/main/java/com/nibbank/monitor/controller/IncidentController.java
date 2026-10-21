package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.CreateIncidentRequest;
import com.nibbank.monitor.controller.dto.IncidentDetailResponse;
import com.nibbank.monitor.controller.dto.LogEntryDTO;
import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.Incident;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.repository.AlertEventRepository;
import com.nibbank.monitor.repository.IncidentRepository;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.TransactionTraceRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/incidents")
public class IncidentController {

    private final IncidentRepository incidentRepository;
    private final AlertEventRepository alertEventRepository;
    private final TransactionTraceRepository transactionTraceRepository;
    private final LogEntryRepository logEntryRepository;

    public IncidentController(IncidentRepository incidentRepository,
                              AlertEventRepository alertEventRepository,
                              TransactionTraceRepository transactionTraceRepository,
                              LogEntryRepository logEntryRepository) {
        this.incidentRepository = incidentRepository;
        this.alertEventRepository = alertEventRepository;
        this.transactionTraceRepository = transactionTraceRepository;
        this.logEntryRepository = logEntryRepository;
    }

    @GetMapping
    public ResponseEntity<Page<Incident>> getIncidents(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String server) {

        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));

        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status.trim())) {
            return ResponseEntity.ok(incidentRepository.findByStatusOrderByCreatedAtDesc(status.toUpperCase().trim(), pageable));
        }
        if (severity != null && !severity.isBlank() && !"ALL".equalsIgnoreCase(severity.trim())) {
            return ResponseEntity.ok(incidentRepository.findBySeverityOrderByCreatedAtDesc(severity.toUpperCase().trim(), pageable));
        }
        if (server != null && !server.isBlank()) {
            return ResponseEntity.ok(incidentRepository.findByServerNameOrderByCreatedAtDesc(server.trim(), pageable));
        }

        return ResponseEntity.ok(incidentRepository.findAllByOrderByCreatedAtDesc(pageable));
    }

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

    @GetMapping("/{id}")
    public ResponseEntity<IncidentDetailResponse> getIncidentDetail(@PathVariable Long id) {
        Incident incident = incidentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Incident not found: " + id));

        AlertEvent relatedAlert = null;
        if (incident.getAlertId() != null) {
            relatedAlert = alertEventRepository.findById(incident.getAlertId()).orElse(null);
        }

        TransactionTrace relatedTransaction = null;
        if (incident.getTransactionId() != null && !incident.getTransactionId().isBlank()) {
            relatedTransaction = transactionTraceRepository.findByTransactionId(incident.getTransactionId()).orElse(null);
        }

        List<LogEntryDTO> relatedLogs = new ArrayList<>();
        if (incident.getTransactionId() != null && !incident.getTransactionId().isBlank()) {
            List<LogEntry> txLogs = logEntryRepository.findByTransactionIdOrderByTimestampAsc(incident.getTransactionId());
            for (LogEntry l : txLogs) {
                relatedLogs.add(LogEntryDTO.fromEntity(l, true));
            }
        }

        return ResponseEntity.ok(new IncidentDetailResponse(incident, relatedAlert, relatedTransaction, relatedLogs));
    }

    @PostMapping
    public ResponseEntity<Incident> createIncident(@RequestBody CreateIncidentRequest request, Authentication authentication) {
        String operator = authentication != null ? authentication.getName() : "OPERATOR";

        if (request.getServerName() == null || request.getServerName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Server name is required.");
        }
        if (request.getSummary() == null || request.getSummary().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Summary / Title is required.");
        }

        String service = request.getServiceName() != null && !request.getServiceName().isBlank() ? request.getServiceName() : "BankingService";
        String severity = request.getSeverity() != null && !request.getSeverity().isBlank() ? request.getSeverity().toUpperCase() : "HIGH";

        Incident incident = new Incident(request.getServerName(), service, severity, request.getSummary());
        if (request.getTitle() != null && !request.getTitle().isBlank()) {
            incident.setTitle(request.getTitle());
        }
        incident.setAlertId(request.getAlertId());
        incident.setTransactionId(request.getTransactionId());
        incident.setAssignedTo(request.getAssignedTo() != null ? request.getAssignedTo() : operator);

        if (request.getInvestigationNotes() != null && !request.getInvestigationNotes().isBlank()) {
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            incident.setInvestigationNotes("[" + timestamp + " - " + operator + "] " + request.getInvestigationNotes());
        }

        // If escalated from an alert, mark alert as acknowledged
        if (request.getAlertId() != null) {
            alertEventRepository.findById(request.getAlertId()).ifPresent(alert -> {
                alert.setAcknowledged(true);
                alert.setAcknowledgedBy(operator);
                alert.setAcknowledgedAt(LocalDateTime.now());
                alertEventRepository.save(alert);
            });
        }

        Incident saved = incidentRepository.save(incident);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PutMapping("/{id}/status")
    public ResponseEntity<Incident> updateStatus(@PathVariable Long id,
                                                @RequestBody Map<String, String> body,
                                                Authentication authentication) {
        String newStatus = body.get("status");
        if (newStatus == null || newStatus.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Field 'status' is required.");
        }

        String operator = authentication != null ? authentication.getName() : "OPERATOR";
        Incident incident = incidentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Incident not found: " + id));

        incident.setStatus(newStatus.toUpperCase().trim());
        incident.setUpdatedAt(LocalDateTime.now());

        if ("RESOLVED".equalsIgnoreCase(newStatus) || "CLOSED".equalsIgnoreCase(newStatus)) {
            incident.setResolvedBy(operator);
            incident.setResolvedAt(LocalDateTime.now());
        }

        return ResponseEntity.ok(incidentRepository.save(incident));
    }

    @PutMapping("/{id}/assign")
    public ResponseEntity<Incident> assignIncident(@PathVariable Long id,
                                                   @RequestBody Map<String, String> body) {
        String assignee = body.get("assignedTo");
        Incident incident = incidentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Incident not found: " + id));

        incident.setAssignedTo(assignee != null ? assignee.trim() : null);
        incident.setUpdatedAt(LocalDateTime.now());

        return ResponseEntity.ok(incidentRepository.save(incident));
    }

    @PostMapping("/{id}/notes")
    public ResponseEntity<Incident> appendNote(@PathVariable Long id,
                                              @RequestBody Map<String, String> body,
                                              Authentication authentication) {
        String note = body.get("note");
        if (note == null || note.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Field 'note' is required.");
        }

        String operator = authentication != null ? authentication.getName() : "OPERATOR";
        Incident incident = incidentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Incident not found: " + id));

        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        String entry = "\n[" + timestamp + " - " + operator + "] " + note.trim();
        String currentNotes = incident.getInvestigationNotes() != null ? incident.getInvestigationNotes() : "";
        incident.setInvestigationNotes(currentNotes + entry);
        incident.setUpdatedAt(LocalDateTime.now());

        return ResponseEntity.ok(incidentRepository.save(incident));
    }
}
