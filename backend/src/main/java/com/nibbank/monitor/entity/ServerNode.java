package com.nibbank.monitor.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "servers", indexes = {
    @Index(name = "idx_server_name", columnList = "name"),
    @Index(name = "idx_server_status", columnList = "status")
})
public class ServerNode {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100)
    private String name;

    @Column(nullable = false, length = 150)
    private String displayName;

    @Column(nullable = false, length = 45)
    private String ipAddress;

    @Column(nullable = false, length = 50)
    private String environment = "PRODUCTION";

    @Column(nullable = false, length = 30)
    private String status = "ONLINE"; // ONLINE, DEGRADED, OFFLINE

    @Column(nullable = false, length = 50)
    private String serverType; // CHANNEL_API, ESB_MIDDLEWARE, CORE_BANKING, PAYMENT_GATEWAY

    @Column(nullable = false, length = 50)
    private String logFormat; // PIPE_DELIMITED, XML_BRACKETED, STRUCTURED_TEXT

    @Column(length = 255)
    private String description;

    @Column(name = "last_heartbeat")
    private LocalDateTime lastHeartbeat;

    @Column(name = "total_log_count")
    private Long totalLogCount = 0L;

    @Column(name = "error_log_count")
    private Long errorLogCount = 0L;

    /** Latest utilisation pushed by the node's metrics agent (0-100, null until the first push). */
    @Column(name = "cpu_percent")
    private Double cpuPercent;

    @Column(name = "memory_percent")
    private Double memoryPercent;

    @Column(name = "disk_percent")
    private Double diskPercent;

    @Column(name = "metrics_updated_at")
    private LocalDateTime metricsUpdatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public ServerNode() {
    }

    public ServerNode(String name, String displayName, String ipAddress, String environment,
                      String status, String serverType, String logFormat, String description) {
        this.name = name;
        this.displayName = displayName;
        this.ipAddress = ipAddress;
        this.environment = environment;
        this.status = status;
        this.serverType = serverType;
        this.logFormat = logFormat;
        this.description = description;
        this.totalLogCount = 0L;
        this.errorLogCount = 0L;
        this.lastHeartbeat = LocalDateTime.now();
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
        if (this.lastHeartbeat == null) {
            this.lastHeartbeat = LocalDateTime.now();
        }
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    // Getters and Setters
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public void setIpAddress(String ipAddress) {
        this.ipAddress = ipAddress;
    }

    public String getEnvironment() {
        return environment;
    }

    public void setEnvironment(String environment) {
        this.environment = environment;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getServerType() {
        return serverType;
    }

    public void setServerType(String serverType) {
        this.serverType = serverType;
    }

    public String getLogFormat() {
        return logFormat;
    }

    public void setLogFormat(String logFormat) {
        this.logFormat = logFormat;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public LocalDateTime getLastHeartbeat() {
        return lastHeartbeat;
    }

    public void setLastHeartbeat(LocalDateTime lastHeartbeat) {
        this.lastHeartbeat = lastHeartbeat;
    }

    public Long getTotalLogCount() {
        return totalLogCount;
    }

    public void setTotalLogCount(Long totalLogCount) {
        this.totalLogCount = totalLogCount;
    }

    public Long getErrorLogCount() {
        return errorLogCount;
    }

    public void setErrorLogCount(Long errorLogCount) {
        this.errorLogCount = errorLogCount;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public Double getCpuPercent() { return cpuPercent; }
    public void setCpuPercent(Double cpuPercent) { this.cpuPercent = cpuPercent; }

    public Double getMemoryPercent() { return memoryPercent; }
    public void setMemoryPercent(Double memoryPercent) { this.memoryPercent = memoryPercent; }

    public Double getDiskPercent() { return diskPercent; }
    public void setDiskPercent(Double diskPercent) { this.diskPercent = diskPercent; }
    
    public LocalDateTime getMetricsUpdatedAt() { return metricsUpdatedAt; }
    public void setMetricsUpdatedAt(LocalDateTime metricsUpdatedAt) { this.metricsUpdatedAt = metricsUpdatedAt; }
}
