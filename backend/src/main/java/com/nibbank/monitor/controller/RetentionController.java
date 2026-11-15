package com.nibbank.monitor.controller;

import com.nibbank.monitor.service.RetentionService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Data-retention policy and on-demand purge (administrators only). */
@RestController
@RequestMapping("/api/admin/retention")
@PreAuthorize("hasRole('ADMIN')")
public class RetentionController {

    private final RetentionService retentionService;

    public RetentionController(RetentionService retentionService) {
        this.retentionService = retentionService;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> describe() {
        return ResponseEntity.ok(retentionService.describe());
    }

    @PostMapping("/run")
    public ResponseEntity<RetentionService.Run> run(Authentication authentication) {
        return ResponseEntity.ok(retentionService.purge(authentication.getName()));
    }
}
