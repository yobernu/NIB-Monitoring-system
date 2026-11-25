package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.AlertDTO;
import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.util.PageRequests;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.Set;
import com.nibbank.monitor.service.AlertingService;
import com.nibbank.monitor.entity.AlertSeverity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** FR-6 alert triage — operators and administrators (ALERTS_MANAGE). */
@RestController
@RequestMapping("/api/alerts")
@PreAuthorize("hasAuthority('ALERTS_MANAGE')")
@Tag(name = "Alerts & Operational Rules", description = "Monitor error/critical log threshold alerts, acknowledge incidents, and trigger emergency email notifications.")
public class AlertController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "severity", "serverName", "acknowledged", "id");

    private static final org.slf4j.Logger SECURITY_AUDIT = org.slf4j.LoggerFactory.getLogger("SECURITY_AUDIT");

    private final AlertingService alertingService;

    public AlertController(AlertingService alertingService) {
        this.alertingService = alertingService;
    }

    @Operation(summary = "Search and list alerts", description = "Paginated operational threshold alerts with severity, status, and keyword filtering.")
    @GetMapping
    public ResponseEntity<Map<String, Object>> getAlerts(
            @RequestParam(required = false) AlertSeverity severity,
            @RequestParam(required = false) Boolean acknowledged,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String direction) {

        Pageable pageable = PageRequests.of(page, size, sortBy, direction, SORTABLE);
        if (search != null && search.length() > 200) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("Search text must be at most 200 characters");
        }

        Page<AlertEvent> pagedResult = alertingService.getPagedAlerts(severity, acknowledged, search, pageable);

        Map<String, Object> res = new HashMap<>();
        res.put("alerts", pagedResult.getContent().stream().map(AlertDTO::from).toList());
        res.put("currentPage", pagedResult.getNumber());
        res.put("totalItems", pagedResult.getTotalElements());
        res.put("totalPages", pagedResult.getTotalPages());
        res.put("unacknowledgedCount", alertingService.getUnacknowledgedCount());

        return ResponseEntity.ok(res);
    }

    @Operation(summary = "List unacknowledged active alerts", description = "Retrieves all current unacknowledged alerts sorted by creation time descending.")
    @GetMapping("/active")
    public ResponseEntity<List<AlertDTO>> getActiveAlerts() {
        return ResponseEntity.ok(alertingService.getUnacknowledgedAlerts().stream().map(AlertDTO::from).toList());
    }

    @Operation(summary = "Acknowledge alert", description = "Marks an alert as acknowledged by the calling operator.")
    @PostMapping("/{id}/acknowledge")
    public ResponseEntity<AlertDTO> acknowledgeAlert(@PathVariable Long id, Authentication authentication) {
        AlertDTO acknowledged = AlertDTO.from(alertingService.acknowledgeAlert(id, authentication.getName()));
        SECURITY_AUDIT.info("ALERT_ACKNOWLEDGED by={} alert={}", authentication.getName(), id);
        return ResponseEntity.ok(acknowledged);
    }

    @Operation(summary = "Dispatch email notification", description = "Triggers an alert email notification through the configured bank SMTP gateway.")
    @PostMapping("/{id}/dispatch-email")
    public ResponseEntity<Map<String, Object>> dispatchEmail(@PathVariable Long id, Authentication authentication) {
        AlertingService.DispatchResult result = alertingService.dispatchEmailNotification(id);
        SECURITY_AUDIT.info("ALERT_EMAIL_DISPATCH by={} alert={} dispatched={}", authentication.getName(), id, result.dispatched());
        Map<String, Object> res = new HashMap<>();
        res.put("dispatched", result.dispatched());
        res.put("message", result.message());
        return ResponseEntity.ok(res);
    }
}
