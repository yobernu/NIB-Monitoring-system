package com.nibbank.monitor.controller;

import com.nibbank.monitor.entity.AlertEvent;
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

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertingService alertingService;

    public AlertController(AlertingService alertingService) {
        this.alertingService = alertingService;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> getAlerts(
            @RequestParam(required = false) AlertSeverity severity,
            @RequestParam(required = false) Boolean acknowledged,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String direction) {

        Sort sort = "asc".equalsIgnoreCase(direction) ? Sort.by(sortBy).ascending() : Sort.by(sortBy).descending();
        Pageable pageable = PageRequest.of(page, size, sort);

        Page<AlertEvent> pagedResult = alertingService.getPagedAlerts(severity, acknowledged, search, pageable);

        Map<String, Object> res = new HashMap<>();
        res.put("alerts", pagedResult.getContent());
        res.put("currentPage", pagedResult.getNumber());
        res.put("totalItems", pagedResult.getTotalElements());
        res.put("totalPages", pagedResult.getTotalPages());
        res.put("unacknowledgedCount", alertingService.getUnacknowledgedCount());

        return ResponseEntity.ok(res);
    }

    @GetMapping("/active")
    public ResponseEntity<List<AlertEvent>> getActiveAlerts() {
        return ResponseEntity.ok(alertingService.getUnacknowledgedAlerts());
    }

    @PostMapping("/{id}/acknowledge")
    public ResponseEntity<AlertEvent> acknowledgeAlert(@PathVariable Long id, Authentication authentication) {
        String username = authentication != null ? authentication.getName() : "OPERATOR";
        return ResponseEntity.ok(alertingService.acknowledgeAlert(id, username));
    }

    @PostMapping("/{id}/dispatch-email")
    public ResponseEntity<Map<String, Object>> dispatchEmail(@PathVariable Long id) {
        boolean sent = alertingService.dispatchEmailNotification(id);
        Map<String, Object> res = new HashMap<>();
        res.put("dispatched", sent);
        res.put("message", sent ? "Email alert successfully dispatched to operations gateway" : "Failed to dispatch email");
        return ResponseEntity.ok(res);
    }
}
