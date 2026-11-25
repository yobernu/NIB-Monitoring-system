package com.nibbank.monitor.controller;

import com.nibbank.monitor.service.RetentionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Data-retention policy and on-demand purge (administrators only). */
@RestController
@RequestMapping("/api/admin/retention")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Data Retention & Compliance", description = "Query data retention rules and execute on-demand compliance purges.")
public class RetentionController {

    private final RetentionService retentionService;

    public RetentionController(RetentionService retentionService) {
        this.retentionService = retentionService;
    }

    @Operation(summary = "Describe data retention policy", description = "Returns active retention periods for logs, traces, and alerts, and scheduled purge status.")
    @GetMapping
    public ResponseEntity<Map<String, Object>> describe() {
        return ResponseEntity.ok(retentionService.describe());
    }

    @Operation(summary = "Trigger manual retention purge", description = "Executes an immediate compliance purge of telemetry records exceeding configured retention thresholds.")
    @PostMapping("/run")
    public ResponseEntity<RetentionService.Run> run(Authentication authentication) {
        return ResponseEntity.ok(retentionService.purge(authentication.getName()));
    }
}
