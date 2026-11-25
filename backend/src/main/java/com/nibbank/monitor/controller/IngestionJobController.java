package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.IngestionJobDTO;
import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.persistence.LogSearch;
import com.nibbank.monitor.service.ingestion.IngestionJobService;
import com.nibbank.monitor.service.ingestion.IngestionRetryService;
import com.nibbank.monitor.service.ingestion.IngestionStatusService;
import com.nibbank.monitor.service.watcher.WatchFolderLayout;
import com.nibbank.monitor.util.PageRequests;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Progress, history, retry and overall state of uploads and folder deliveries (FR-1.1 / FR-1.2). */
@RestController
@RequestMapping("/api/ingestion")
@PreAuthorize("hasAuthority('SERVERS_MANAGE')")
@Tag(name = "Ingestion", description = "Ingestion jobs of uploaded and delivered log files: progress, history, retry, and the state of the watch folders.")
public class IngestionJobController {

    private static final int MAX_QUERY = 100;

    private final IngestionJobService jobService;
    private final IngestionRetryService retryService;
    private final IngestionStatusService statusService;
    private final com.nibbank.monitor.repository.IngestionJobRepository jobs;

    public IngestionJobController(IngestionJobService jobService, IngestionRetryService retryService,
                                  IngestionStatusService statusService,
                                  com.nibbank.monitor.repository.IngestionJobRepository jobs) {
        this.jobService = jobService;
        this.retryService = retryService;
        this.statusService = statusService;
        this.jobs = jobs;
    }

    @Operation(summary = "List ingestion jobs", description = "Newest first. Filters: status (comma-separated), source (UPLOAD, WATCHER), "
        + "serverName ('_unrouted' = files that could not be attributed), from / to (creation time, ISO date or date-time), "
        + "q (part of the file name).")
    @GetMapping("/jobs")
    public ResponseEntity<Map<String, Object>> list(@RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "20") int size,
                                                    @RequestParam(required = false) String status,
                                                    @RequestParam(required = false) String source,
                                                    @RequestParam(required = false) String serverName,
                                                    @RequestParam(required = false) String from,
                                                    @RequestParam(required = false) String to,
                                                    @RequestParam(required = false) String q) {
        var pageable = PageRequests.of(page, size, Sort.by(Sort.Direction.DESC, "id"));
        Set<IngestionJob.Status> statuses = statuses(status);
        IngestionJob.Source src = source(source);
        LocalDateTime fromTime = time(from, "from", false);
        LocalDateTime toTime = time(to, "to", true);
        String name = q == null || q.isBlank() ? null : q.trim();
        if (name != null && name.length() > MAX_QUERY) {
            throw ApiException.badRequest("Parameter 'q' is limited to " + MAX_QUERY + " characters");
        }
        String node = serverName == null || serverName.isBlank() ? null : serverName.trim();

        Specification<IngestionJob> spec = (root, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            if (!statuses.isEmpty()) {
                all.add(root.get("status").in(statuses));
            }
            if (src != null) {
                all.add(cb.equal(root.get("source"), src));
            }
            if (node != null) {
                all.add(WatchFolderLayout.UNROUTED.equals(node) ? cb.isNull(root.get("serverName")) : cb.equal(root.get("serverName"), node));
            }
            if (fromTime != null) {
                all.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromTime));
            }
            if (toTime != null) {
                all.add(cb.lessThan(root.get("createdAt"), toTime));
            }
            if (name != null) {
                all.add(cb.like(cb.lower(root.get("fileName")), "%" + LogSearch.escapeLike(name.toLowerCase(Locale.ROOT)) + "%", '\\'));
            }
            return cb.and(all.toArray(Predicate[]::new));
        };
        Page<IngestionJob> result = jobs.findAll(spec, pageable);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobs", result.getContent().stream().map(IngestionJobDTO::from).toList());
        body.put("currentPage", result.getNumber());
        body.put("totalItems", result.getTotalElements());
        body.put("totalPages", result.getTotalPages());
        return ResponseEntity.ok(body);
    }

    @Operation(summary = "Get one ingestion job", description = "Progress, counters, outcome and reason of one job.")
    @GetMapping("/jobs/{id}")
    public ResponseEntity<IngestionJobDTO> get(@PathVariable Long id) {
        return ResponseEntity.ok(IngestionJobDTO.from(jobService.get(id)));
    }

    @Operation(summary = "Retry an ingestion job", description = "Takes a FAILED or fixable REJECTED folder delivery again as a new job "
        + "(202). serverName is required only for files that could not be attributed to a node. 409: JOB_NOT_RETRYABLE, "
        + "JOB_SUPERSEDED, RE_UPLOAD_REQUIRED (uploads), FILE_GONE.")
    @PostMapping("/jobs/{id}/retry")
    public ResponseEntity<IngestionJobDTO> retry(@PathVariable Long id,
                                                 @RequestParam(required = false) String serverName,
                                                 Authentication authentication) {
        IngestionJob next = retryService.retry(id, serverName, authentication.getName());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(IngestionJobDTO.from(next));
    }

    @Operation(summary = "Ingestion status", description = "Watcher scans, free disk, files waiting per node, pending and recent jobs (24 h), "
        + "silent nodes and ingestion workers.")
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok(statusService.status());
    }

    private static Set<IngestionJob.Status> statuses(String raw) {
        Set<IngestionJob.Status> out = EnumSet.noneOf(IngestionJob.Status.class);
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String s : raw.split(",")) {
            try {
                out.add(IngestionJob.Status.valueOf(s.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("Parameter 'status' accepts: " + String.join(", ",
                    EnumSet.allOf(IngestionJob.Status.class).stream().map(Enum::name).toList()));
            }
        }
        return out;
    }

    private static IngestionJob.Source source(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return IngestionJob.Source.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Parameter 'source' must be UPLOAD or WATCHER");
        }
    }

    /** ISO date (start of day; for 'to' the next day, so the day is included) or date-time. */
    private static LocalDateTime time(String raw, String param, boolean endOfDay) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String v = raw.trim();
        try {
            if (v.length() == 10) {
                LocalDate d = LocalDate.parse(v);
                return endOfDay ? d.plusDays(1).atStartOfDay() : d.atStartOfDay();
            }
            return LocalDateTime.parse(v);
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest("Parameter '" + param + "' must be an ISO date (2026-11-25) or date-time (2026-11-25T08:00:00)");
        }
    }
}
