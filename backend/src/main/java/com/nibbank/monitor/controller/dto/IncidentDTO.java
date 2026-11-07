package com.nibbank.monitor.controller.dto;

import com.nibbank.monitor.entity.Incident;
import com.nibbank.monitor.util.PiiMasker;

import java.time.LocalDateTime;

/** API view of an incident; free-text fields (summary, notes) are PII-masked. */
public record IncidentDTO(
    Long id,
    String title,
    String serverName,
    String serviceName,
    String severity,
    String status,
    String summary,
    int occurrenceCount,
    Long alertId,
    String transactionId,
    String investigationNotes,
    String assignedTo,
    String resolvedBy,
    LocalDateTime firstSeenAt,
    LocalDateTime lastSeenAt,
    LocalDateTime createdAt,
    LocalDateTime updatedAt,
    LocalDateTime resolvedAt) {

    public static IncidentDTO from(Incident i) {
        if (i == null) {
            return null;
        }
        return new IncidentDTO(i.getId(), PiiMasker.maskText(i.getTitle()), i.getServerName(), i.getServiceName(),
            i.getSeverity(), i.getStatus(), PiiMasker.maskText(i.getSummary()), i.getOccurrenceCount(), i.getAlertId(),
            i.getTransactionId(), PiiMasker.maskText(i.getInvestigationNotes()), i.getAssignedTo(), i.getResolvedBy(),
            i.getFirstSeenAt(), i.getLastSeenAt(), i.getCreatedAt(), i.getUpdatedAt(), i.getResolvedAt());
    }
}
