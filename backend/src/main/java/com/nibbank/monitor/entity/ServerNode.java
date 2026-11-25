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

    // ---- ingestion profile (editable by administrators; NULL = not configured) ----

    /** Position in the payment pipeline; only breaks ties between hops logged at the same instant. */
    @Column(name = "pipeline_order")
    private Integer pipelineOrder;

    /** The node completes a transaction (core banking or the national switch). */
    @Column(name = "terminal_hop", nullable = false)
    private Boolean terminalHop = false;

    /** Channel code given to transactions that enter the pipeline at this node, e.g. SUPERAPP. */
    @Column(length = 50)
    private String channel;

    /** Comma-separated file-name globs routing flat files dropped in the watch root to this node. */
    @Column(name = "file_name_patterns", length = 255)
    private String fileNamePatterns;

    /** Zone of time stamps written without an offset (IANA id); NULL = application zone. */
    @Column(name = "time_zone", length = 64)
    private String timeZone;

    /** Lowest source level stored (INFO drops DEBUG/TRACE, WARN also drops INFO); NULL = keep all. */
    @Column(name = "min_level", length = 10)
    private String minLevel;

    /** A file is expected at least this often; NULL disables the silence alert for the node. */
    @Column(name = "expected_interval_minutes")
    private Integer expectedIntervalMinutes;

    @Column(name = "last_file_received_at")
    private LocalDateTime lastFileReceivedAt;

    @Column(name = "last_live_critical_at")
    private LocalDateTime lastLiveCriticalAt;

    /** AUTO = status set by ingestion/rules (may recover automatically); MANUAL = set by an operator. */
    @Column(name = "status_source", nullable = false, length = 10)
    private String statusSource = "MANUAL";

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

    public Integer getPipelineOrder() { return pipelineOrder; }
    public void setPipelineOrder(Integer pipelineOrder) { this.pipelineOrder = pipelineOrder; }
    public boolean isTerminalHop() { return Boolean.TRUE.equals(terminalHop); }
    public void setTerminalHop(boolean terminalHop) { this.terminalHop = terminalHop; }
    public String getChannel() { return channel; }
    public void setChannel(String channel) { this.channel = channel; }
    public String getFileNamePatterns() { return fileNamePatterns; }
    public void setFileNamePatterns(String fileNamePatterns) { this.fileNamePatterns = fileNamePatterns; }
    public String getTimeZone() { return timeZone; }
    public void setTimeZone(String timeZone) { this.timeZone = timeZone; }
    public String getMinLevel() { return minLevel; }
    public void setMinLevel(String minLevel) { this.minLevel = minLevel; }
    public Integer getExpectedIntervalMinutes() { return expectedIntervalMinutes; }
    public void setExpectedIntervalMinutes(Integer expectedIntervalMinutes) { this.expectedIntervalMinutes = expectedIntervalMinutes; }
    public LocalDateTime getLastFileReceivedAt() { return lastFileReceivedAt; }
    public void setLastFileReceivedAt(LocalDateTime lastFileReceivedAt) { this.lastFileReceivedAt = lastFileReceivedAt; }
    public LocalDateTime getLastLiveCriticalAt() { return lastLiveCriticalAt; }
    public void setLastLiveCriticalAt(LocalDateTime lastLiveCriticalAt) { this.lastLiveCriticalAt = lastLiveCriticalAt; }
    public String getStatusSource() { return statusSource; }
    public void setStatusSource(String statusSource) { this.statusSource = statusSource; }
}
