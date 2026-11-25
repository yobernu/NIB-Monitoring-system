package com.nibbank.monitor.controller.dto;

import com.nibbank.monitor.entity.IngestionJob;

import java.time.Duration;
import java.time.LocalDateTime;

/** Public view of an ingestion job (the server-side spool path is never exposed). */
public record IngestionJobDTO(
    Long id,
    String source,
    String fileName,
    String serverName,
    String status,
    long totalBytes,
    long processedBytes,
    int progressPercent,
    long linesRead,
    long ingestedCount,
    long filteredCount,
    long skippedCount,
    long redactedCount,
    long futureDatedCount,
    /** Machine-readable cause of a REJECTED / FAILED job (e.g. FORMAT_MISMATCH, NODE_NOT_REGISTERED). */
    String reasonCode,
    String errorMessage,
    String createdBy,
    LocalDateTime createdAt,
    LocalDateTime startedAt,
    LocalDateTime finishedAt,
    Long durationMs) {

    public static IngestionJobDTO from(IngestionJob j) {
        int percent;
        if (j.getStatus() == IngestionJob.Status.COMPLETED) {
            percent = 100;
        } else if (j.getTotalBytes() > 0) {
            percent = (int) Math.min(99, j.getProcessedBytes() * 100 / j.getTotalBytes());
        } else {
            percent = 0;
        }
        Long duration = j.getStartedAt() == null ? null
            : Duration.between(j.getStartedAt(), j.getFinishedAt() != null ? j.getFinishedAt() : LocalDateTime.now()).toMillis();
        return new IngestionJobDTO(j.getId(), j.getSource().name(), j.getFileName(), j.getServerName(), j.getStatus().name(),
            j.getTotalBytes(), Math.min(j.getProcessedBytes(), j.getTotalBytes()), percent, j.getLinesRead(),
            j.getIngestedCount(), j.getFilteredCount(), j.getSkippedCount(), j.getRedactedCount(), j.getFutureDatedCount(),
            j.getReasonCode(), j.getErrorMessage(), j.getCreatedBy(),
            j.getCreatedAt(), j.getStartedAt(), j.getFinishedAt(), duration);
    }
}
