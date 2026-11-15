package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.IngestionJobDTO;
import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.service.ingestion.IngestionJobService;
import com.nibbank.monitor.util.PageRequests;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Progress and history of log uploads and watcher files (FR-1.1 / FR-1.2). */
@RestController
@RequestMapping("/api/ingestion/jobs")
@PreAuthorize("hasAuthority('SERVERS_MANAGE')")
public class IngestionJobController {

    private final IngestionJobService jobService;

    public IngestionJobController(IngestionJobService jobService) {
        this.jobService = jobService;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(@RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "20") int size,
                                                    @RequestParam(required = false) String status) {
        PageRequests.of(page, size, org.springframework.data.domain.Sort.unsorted()); // validates page/size
        IngestionJob.Status parsed = null;
        if (status != null && !status.isBlank()) {
            try {
                parsed = IngestionJob.Status.valueOf(status.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("Parameter 'status' must be one of: QUEUED, RUNNING, COMPLETED, FAILED");
            }
        }
        Page<IngestionJob> result = jobService.list(page, size, parsed);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobs", result.getContent().stream().map(IngestionJobDTO::from).toList());
        body.put("currentPage", result.getNumber());
        body.put("totalItems", result.getTotalElements());
        body.put("totalPages", result.getTotalPages());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/{id}")
    public ResponseEntity<IngestionJobDTO> get(@PathVariable Long id) {
        return ResponseEntity.ok(IngestionJobDTO.from(jobService.get(id)));
    }
}
