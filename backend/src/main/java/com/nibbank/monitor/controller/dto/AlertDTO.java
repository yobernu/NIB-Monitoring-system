package com.nibbank.monitor.controller.dto;

import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.util.PiiMasker;

import java.time.LocalDateTime;

/** API view of an alert; the description (derived from log text) is PII-masked. */
public record AlertDTO(
    Long id,
    String title,
    String description,
    AlertSeverity severity,
    String serverName,
    String serviceName,
    String transactionId,
    Long logEntryId,
    LocalDateTime createdAt,
    Boolean acknowledged,
    String acknowledgedBy,
    LocalDateTime acknowledgedAt,
    Boolean emailDispatched,
    String dispatchError,
    String ruleKey,
    Long incidentId) {

    public static AlertDTO from(AlertEvent a) {
        if (a == null) {
            return null;
        }
        return new AlertDTO(a.getId(), PiiMasker.maskText(a.getTitle()), PiiMasker.maskText(a.getDescription()),
            a.getSeverity(), a.getServerName(), a.getServiceName(), a.getTransactionId(), a.getLogEntryId(),
            a.getCreatedAt(), a.getAcknowledged(), a.getAcknowledgedBy(), a.getAcknowledgedAt(),
            a.getEmailDispatched(), a.getDispatchError(), a.getRuleKey(), a.getIncidentId());
    }
}
