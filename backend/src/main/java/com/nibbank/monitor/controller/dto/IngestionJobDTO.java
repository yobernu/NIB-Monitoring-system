package com.nibbank.monitor.controller.dto;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.service.ingestion.IngestionRetryService;

import java.time.Duration;
import java.time.LocalDateTime;

/** Public view of an ingestion job (server-side spool and archive paths are never exposed). */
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
    long historicalErrorCount,
    /** Machine-readable cause of a REJECTED / FAILED / RETRYING job (e.g. FORMAT_MISMATCH, UNKNOWN_NODE). */
    String reasonCode,
    String errorMessage,
    int attempts,
    LocalDateTime nextRetryAt,
    Long duplicateOfJobId,
    /** This delivery continues that job's content (growing log); ingestion started at {@code startOffset}. */
    Long extendsJobId,
    Long retryOfJobId,
    long startOffset,
    /** Where the file was delivered, relative to its watch folder (never a server path). */
    String sourcePath,
    /** An operator can retry the job (POST /api/ingestion/jobs/{id}/retry). */
    boolean retryable,
    /** A retry must name the node (the file could not be attributed). */
    boolean nodeChoiceRequired,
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
            j.getHistoricalErrorCount(), j.getReasonCode(), j.getErrorMessage(), j.getAttempts(), j.getNextRetryAt(),
            j.getDuplicateOfJobId(), j.getExtendsJobId(), j.getRetryOfJobId(), j.getStartOffset(), j.getSourcePath(),
            IngestionRetryService.isRetryable(j),
            IngestionRetryService.isRetryable(j) && IngestionRetryService.needsNodeChoice(j.getReasonCode()),
            j.getCreatedBy(),
            j.getCreatedAt(), j.getStartedAt(), j.getFinishedAt(), duration);
    }
}
