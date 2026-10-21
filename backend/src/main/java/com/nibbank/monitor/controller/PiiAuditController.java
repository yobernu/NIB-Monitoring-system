package com.nibbank.monitor.controller;

import com.nibbank.monitor.entity.PiiAuditLog;
import com.nibbank.monitor.repository.PiiAuditLogRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/audit/pii")
public class PiiAuditController {

    private final PiiAuditLogRepository auditLogRepository;

    public PiiAuditController(PiiAuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> getAuditLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        Pageable pageable = PageRequest.of(page, size, Sort.by("timestamp").descending());
        Page<PiiAuditLog> paged = auditLogRepository.findAllByOrderByTimestampDesc(pageable);

        Map<String, Object> res = new HashMap<>();
        res.put("auditLogs", paged.getContent());
        res.put("currentPage", paged.getNumber());
        res.put("totalItems", paged.getTotalElements());
        res.put("totalPages", paged.getTotalPages());

        return ResponseEntity.ok(res);
    }
}
