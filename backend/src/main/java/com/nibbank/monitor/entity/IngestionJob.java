package com.nibbank.monitor.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * One file being ingested (an operator upload or a file picked up by the directory watcher).
 * <p>
 * Progress ({@code linesRead}, counters) is written in the same database transaction as each chunk
 * of log lines, so after a crash the job resumes exactly after the last committed chunk: no line is
 * lost and none is stored twice. The SHA-256 checksum prevents the same file from being ingested
 * twice for the same node.
 */
@Entity
@Table(name = "ingestion_jobs", indexes = {
    @Index(name = "idx_job_checksum", columnList = "checksum_sha256, server_name"),
    @Index(name = "idx_job_status_created", columnList = "status, created_at")
})
public class IngestionJob {

    public enum Source { UPLOAD, WATCHER }

    public enum Status {
        QUEUED, RUNNING, COMPLETED, FAILED;

        public boolean isTerminal() {
            return this == COMPLETED || this == FAILED;
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private Source source;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 20)
    private Status status = Status.QUEUED;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "server_name", nullable = false, length = 100)
    private String serverName;

    @Column(name = "log_format", nullable = false, length = 50)
    private String logFormat;

    @Column(name = "is_online", nullable = false)
    private Boolean online = true;

    @Column(name = "checksum_sha256", nullable = false, length = 64)
    private String checksumSha256;

    /** Server-side copy being ingested (never derived from the client's file name). */
    @Column(name = "spool_path", length = 1024)
    private String spoolPath;

    @Column(name = "total_bytes", nullable = false)
    private Long totalBytes = 0L;

    @Column(name = "processed_bytes", nullable = false)
    private Long processedBytes = 0L;

    /** Physical lines consumed and committed (the resume point). */
    @Column(name = "lines_read", nullable = false)
    private Long linesRead = 0L;

    @Column(name = "ingested_count", nullable = false)
    private Long ingestedCount = 0L;

    /** Infrastructure noise (ORM chatter, stack frames) dropped on purpose (FR-1.4). */
    @Column(name = "filtered_count", nullable = false)
    private Long filteredCount = 0L;

    /** Lines that could not be parsed or stored. */
    @Column(name = "skipped_count", nullable = false)
    private Long skippedCount = 0L;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "created_by", length = 50)
    private String createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public IngestionJob() {
    }

    public IngestionJob(Source source, String fileName, String serverName, String logFormat, boolean online,
                        String checksumSha256, long totalBytes, String createdBy) {
        this.source = source;
        this.fileName = fileName;
        this.serverName = serverName;
        this.logFormat = logFormat;
        this.online = online;
        this.checksumSha256 = checksumSha256;
        this.totalBytes = totalBytes;
        this.createdBy = createdBy;
    }

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Source getSource() { return source; }
    public void setSource(Source source) { this.source = source; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public String getFileName() { return fileName; }
    public void setFileName(String fileName) { this.fileName = fileName; }
    public String getServerName() { return serverName; }
    public void setServerName(String serverName) { this.serverName = serverName; }
    public String getLogFormat() { return logFormat; }
    public void setLogFormat(String logFormat) { this.logFormat = logFormat; }
    public boolean isOnline() { return Boolean.TRUE.equals(online); }
    public void setOnline(boolean online) { this.online = online; }
    public String getChecksumSha256() { return checksumSha256; }
    public void setChecksumSha256(String checksumSha256) { this.checksumSha256 = checksumSha256; }
    public String getSpoolPath() { return spoolPath; }
    public void setSpoolPath(String spoolPath) { this.spoolPath = spoolPath; }
    public long getTotalBytes() { return totalBytes == null ? 0 : totalBytes; }
    public void setTotalBytes(long totalBytes) { this.totalBytes = totalBytes; }
    public long getProcessedBytes() { return processedBytes == null ? 0 : processedBytes; }
    public void setProcessedBytes(long processedBytes) { this.processedBytes = processedBytes; }
    public long getLinesRead() { return linesRead == null ? 0 : linesRead; }
    public void setLinesRead(long linesRead) { this.linesRead = linesRead; }
    public long getIngestedCount() { return ingestedCount == null ? 0 : ingestedCount; }
    public void setIngestedCount(long ingestedCount) { this.ingestedCount = ingestedCount; }
    public long getFilteredCount() { return filteredCount == null ? 0 : filteredCount; }
    public void setFilteredCount(long filteredCount) { this.filteredCount = filteredCount; }
    public long getSkippedCount() { return skippedCount == null ? 0 : skippedCount; }
    public void setSkippedCount(long skippedCount) { this.skippedCount = skippedCount; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public LocalDateTime getFinishedAt() { return finishedAt; }
    public void setFinishedAt(LocalDateTime finishedAt) { this.finishedAt = finishedAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
