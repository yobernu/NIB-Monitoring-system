package com.nibbank.monitor.controller;

import com.nibbank.monitor.entity.PiiAuditLog;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.PiiAuditLogRepository;
import com.nibbank.monitor.util.PageRequests;
import com.nibbank.monitor.util.PiiMasker;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** FR-4.4 read-only view of the append-only PII access ledger (auditors and administrators). */
@RestController
@RequestMapping("/api/audit/pii")
@PreAuthorize("hasAuthority('PII_DECRYPT')")
@Tag(name = "PII Compliance Audit", description = "Query immutable compliance audit trails of customer account/phone decryption events.")
public class PiiAuditController {

    private final PiiAuditLogRepository auditLogRepository;

    public PiiAuditController(PiiAuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    public record AuditEntry(Long id, String operatorUsername, String action, Long recordId, String resourceType,
                             String maskedData, String justification, String clientIp, LocalDateTime timestamp) {
        static AuditEntry from(PiiAuditLog a) {
            return new AuditEntry(a.getId(), a.getOperatorUsername(), a.getAction(), a.getRecordId(), a.getResourceType(),
                PiiMasker.maskText(a.getMaskedData()), PiiMasker.maskText(a.getJustification()), a.getClientIp(), a.getTimestamp());
        }
    }

    @Operation(summary = "Search PII unmasking audit trail", description = "Immutable audit ledger of every sensitive customer PII decryption event, including operator, timestamp, justification, and client IP.")
    @GetMapping
    public ResponseEntity<Map<String, Object>> getAuditLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String operator,
            @RequestParam(required = false) Long recordId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        if (from != null && to != null && from.isAfter(to)) {
            throw ApiException.badRequest("'from' must be on or before 'to'");
        }
        if (operator != null && operator.length() > 50) {
            throw ApiException.badRequest("Operator must be at most 50 characters");
        }
        String op = operator == null || operator.isBlank() ? null : operator.trim().toLowerCase(Locale.ROOT);
        Page<PiiAuditLog> result = auditLogRepository.search(op, recordId,
            from == null ? null : from.atStartOfDay(),
            to == null ? null : to.plusDays(1).atStartOfDay(),
            PageRequests.of(page, size, Sort.unsorted()));

        Map<String, Object> res = new HashMap<>();
        res.put("auditLogs", result.getContent().stream().map(AuditEntry::from).toList());
        res.put("currentPage", result.getNumber());
        res.put("totalItems", result.getTotalElements());
        res.put("totalPages", result.getTotalPages());
        return ResponseEntity.ok(res);
    }
}
