package com.nibbank.monitor.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "alerts", indexes = {
    @Index(name = "idx_alert_severity", columnList = "severity"),
    @Index(name = "idx_alert_created_at", columnList = "created_at"),
    @Index(name = "idx_alert_server", columnList = "server_name"),
    @Index(name = "idx_alert_rule_key", columnList = "rule_key"),
    @Index(name = "idx_alert_ack_created", columnList = "acknowledged, created_at")
})
public class AlertEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.TABLE, generator = "alerts_ids")
    @TableGenerator(name = "alerts_ids", table = IdBlocks.TABLE, pkColumnName = IdBlocks.NAME_COLUMN,
        valueColumnName = IdBlocks.VALUE_COLUMN, pkColumnValue = "alerts", allocationSize = IdBlocks.BLOCK_SIZE)
    private Long id;

    @Column(nullable = false, length = 150)
    private String title;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AlertSeverity severity; // LOW, MEDIUM, HIGH, CRITICAL

    @Column(name = "server_name", nullable = false, length = 100)
    private String serverName;

    @Column(name = "service_name", length = 100)
    private String serviceName;

    @Column(name = "transaction_id", length = 100)
    private String transactionId;

    @Column(name = "log_entry_id")
    private Long logEntryId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private Boolean acknowledged = false;

    @Column(name = "acknowledged_by", length = 50)
    private String acknowledgedBy;

    @Column(name = "acknowledged_at")
    private LocalDateTime acknowledgedAt;

    @Column(name = "email_dispatched", nullable = false)
    private Boolean emailDispatched = false;

    @Column(name = "dispatch_error", length = 255)
    private String dispatchError;

    /** Set for alerts raised by the rules engine (e.g. "BURST:nib-wso2-esb01"); used for de-duplication. */
    @Column(name = "rule_key", length = 150)
    private String ruleKey;

    /** Incident this alert was escalated to (an alert can be escalated only once). */
    @Column(name = "incident_id")
    private Long incidentId;

    public AlertEvent() {
    }

    public AlertEvent(String title, String description, AlertSeverity severity,
                      String serverName, String serviceName, String transactionId, Long logEntryId) {
        this.title = title;
        this.description = description;
        this.severity = severity;
        this.serverName = serverName;
        this.serviceName = serviceName;
        this.transactionId = transactionId;
        this.logEntryId = logEntryId;
        this.acknowledged = false;
        this.emailDispatched = false;
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
        if (this.acknowledged == null) {
            this.acknowledged = false;
        }
        if (this.emailDispatched == null) {
            this.emailDispatched = false;
        }
    }

    // Getters and Setters
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public AlertSeverity getSeverity() {
        return severity;
    }

    public void setSeverity(AlertSeverity severity) {
        this.severity = severity;
    }

    public String getServerName() {
        return serverName;
    }

    public void setServerName(String serverName) {
        this.serverName = serverName;
    }

    public String getServiceName() {
        return serviceName;
    }

    public void setServiceName(String serviceName) {
        this.serviceName = serviceName;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public Long getLogEntryId() {
        return logEntryId;
    }

    public void setLogEntryId(Long logEntryId) {
        this.logEntryId = logEntryId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public Boolean getAcknowledged() {
        return acknowledged;
    }

    public void setAcknowledged(Boolean acknowledged) {
        this.acknowledged = acknowledged;
    }

    public String getAcknowledgedBy() {
        return acknowledgedBy;
    }

    public void setAcknowledgedBy(String acknowledgedBy) {
        this.acknowledgedBy = acknowledgedBy;
    }

    public LocalDateTime getAcknowledgedAt() {
        return acknowledgedAt;
    }

    public void setAcknowledgedAt(LocalDateTime acknowledgedAt) {
        this.acknowledgedAt = acknowledgedAt;
    }

    public Boolean getEmailDispatched() {
        return emailDispatched;
    }

    public void setEmailDispatched(Boolean emailDispatched) {
        this.emailDispatched = emailDispatched;
    }

    public String getDispatchError() {
        return dispatchError;
    }

    public void setDispatchError(String dispatchError) {
        this.dispatchError = dispatchError;
    }

    public String getRuleKey() {
        return ruleKey;
    }

    public void setRuleKey(String ruleKey) {
        this.ruleKey = ruleKey;
    }

    public Long getIncidentId() {
        return incidentId;
    }

    public void setIncidentId(Long incidentId) {
        this.incidentId = incidentId;
    }
}
