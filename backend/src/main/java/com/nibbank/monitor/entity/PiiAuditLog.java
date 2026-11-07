package com.nibbank.monitor.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@org.hibernate.annotations.Immutable
@Table(name = "pii_audit_logs", indexes = {
    @Index(name = "idx_pii_audit_user", columnList = "operator_username"),
    @Index(name = "idx_pii_audit_timestamp", columnList = "timestamp")
})
public class PiiAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "operator_username", nullable = false, length = 50)
    private String operatorUsername;

    @Column(nullable = false, length = 50)
    private String action; // VIEW_MASKED_PII, UNMASK_PHONE, UNMASK_ACCOUNT, EXPORT_PII

    @Column(name = "record_id")
    private Long recordId;

    @Column(name = "resource_type", nullable = false, length = 50)
    private String resourceType; // LOG_ENTRY, TRANSACTION_TRACE

    @Column(name = "masked_data", nullable = false, length = 150)
    private String maskedData;

    @Column(length = 255)
    private String justification;

    @Column(name = "client_ip", length = 45)
    private String clientIp;

    @Column(nullable = false)
    private LocalDateTime timestamp;

    public PiiAuditLog() {
    }

    public PiiAuditLog(String operatorUsername, String action, Long recordId, String resourceType,
                       String maskedData, String justification, String clientIp) {
        this.operatorUsername = operatorUsername;
        this.action = action;
        this.recordId = recordId;
        this.resourceType = resourceType;
        this.maskedData = maskedData;
        this.justification = justification;
        this.clientIp = clientIp;
        this.timestamp = LocalDateTime.now();
    }

    @PrePersist
    protected void onCreate() {
        if (this.timestamp == null) {
            this.timestamp = LocalDateTime.now();
        }
    }

    // Getters and Setters
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getOperatorUsername() {
        return operatorUsername;
    }

    public void setOperatorUsername(String operatorUsername) {
        this.operatorUsername = operatorUsername;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public Long getRecordId() {
        return recordId;
    }

    public void setRecordId(Long recordId) {
        this.recordId = recordId;
    }

    public String getResourceType() {
        return resourceType;
    }

    public void setResourceType(String resourceType) {
        this.resourceType = resourceType;
    }

    public String getMaskedData() {
        return maskedData;
    }

    public void setMaskedData(String maskedData) {
        this.maskedData = maskedData;
    }

    public String getJustification() {
        return justification;
    }

    public void setJustification(String justification) {
        this.justification = justification;
    }

    public String getClientIp() {
        return clientIp;
    }

    public void setClientIp(String clientIp) {
        this.clientIp = clientIp;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(LocalDateTime timestamp) {
        this.timestamp = timestamp;
    }
}
