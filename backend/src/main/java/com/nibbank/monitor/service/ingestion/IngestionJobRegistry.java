package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.IngestionJob.Source;
import com.nibbank.monitor.entity.IngestionJob.Status;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.watcher.WatchFolderLayout;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Every decision that creates an ingestion job, each in its own transaction. Decisions for one node hold that
 * node's row lock, so an upload and a watcher delivery of the same content, or two scans, can never both be
 * accepted: the second one sees the first job and becomes a duplicate.
 */
@Component
public class IngestionJobRegistry {

    /** States in which the same content for the same node must not be ingested again. */
    static final Set<Status> BLOCKS_DUPLICATE = EnumSet.of(Status.CLAIMING, Status.QUEUED, Status.RUNNING,
        Status.RETRYING, Status.COMPLETED);
    static final Set<Status> PENDING_UPLOAD = EnumSet.of(Status.QUEUED, Status.RUNNING, Status.RETRYING);

    private final IngestionJobRepository jobs;
    private final ServerNodeRepository nodes;
    private final Clock clock;

    public IngestionJobRegistry(IngestionJobRepository jobs, ServerNodeRepository nodes, Clock clock) {
        this.jobs = jobs;
        this.nodes = nodes;
        this.clock = clock;
    }

    /** Outcome of a watcher claim: a new CLAIMING job, or a DUPLICATE job pointing at {@code duplicateOf}. */
    public record Claim(IngestionJob job, IngestionJob duplicateOf) {

        public boolean isDuplicate() {
            return duplicateOf != null;
        }
    }

    /** A spooled upload: 409 DUPLICATE_FILE, 503 INGESTION_QUEUE_FULL, else a QUEUED job. */
    @Transactional
    public IngestionJob registerUpload(String fileName, String node, String format, String checksum, long size,
                                       String spoolPath, String username, int maxQueuedUploads) {
        nodes.lockByName(node);
        List<IngestionJob> existing = jobs.findByChecksumSha256AndServerNameAndStatusInOrderByIdDesc(checksum, node, BLOCKS_DUPLICATE);
        if (!existing.isEmpty()) {
            IngestionJob d = existing.get(0);
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_FILE",
                "This file was already " + (d.getStatus() == Status.COMPLETED ? "ingested" : "submitted")
                    + " for " + node + " (job #" + d.getId() + ", " + d.getStatus().name().toLowerCase() + ").");
        }
        if (jobs.countBySourceAndStatusIn(Source.UPLOAD, PENDING_UPLOAD) >= maxQueuedUploads) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "INGESTION_QUEUE_FULL",
                "The ingestion queue is full (" + maxQueuedUploads + " files waiting). Try again in a few minutes.");
        }
        IngestionJob job = new IngestionJob(Source.UPLOAD, fileName, node, format, true, checksum, size, username);
        job.setStatus(Status.QUEUED);
        job.setSpoolPath(spoolPath);
        continueFailedAttempt(job);
        return jobs.save(job);
    }

    /**
     * A stable, inspected watcher file routed to {@code node}: a DUPLICATE job when the same content is already
     * ingested / pending for the node, else a CLAIMING job whose processing path is fixed before the file moves.
     */
    @Transactional
    public Claim claimWatcherFile(WatchFolderLayout layout, String fileName, String node, String format, String checksum,
                                  long contentBytes, String sourceRelative) {
        nodes.lockByName(node);
        List<IngestionJob> existing = jobs.findByChecksumSha256AndServerNameAndStatusInOrderByIdDesc(checksum, node, BLOCKS_DUPLICATE);
        IngestionJob job = new IngestionJob(Source.WATCHER, fileName, node, format, true, checksum, contentBytes, null);
        job.setSourcePath(sourceRelative);
        if (!existing.isEmpty()) {
            IngestionJob original = existing.get(0);
            job.setStatus(Status.DUPLICATE);
            job.setDuplicateOfJobId(original.getId());
            job.setReasonCode("DUPLICATE_CONTENT");
            job.setErrorMessage("Same content as job #" + original.getId() + " (" + original.getStatus().name().toLowerCase() + "); not ingested again.");
            job.setFinishedAt(LocalDateTime.now(clock));
            return new Claim(jobs.save(job), original);
        }
        job.setStatus(Status.CLAIMING);
        job = jobs.save(job);
        job.setSpoolPath(layout.processingTarget(node, job.getId(), fileName).toString());
        continueFailedAttempt(job);
        return new Claim(jobs.save(job), null);
    }

    /** A delivered file that will not be ingested (unknown node, unsafe or unsupported file…). */
    @Transactional
    public IngestionJob recordRejected(String fileName, String node, String format, String reasonCode, String detail,
                                       String sourceRelative, long size) {
        IngestionJob job = new IngestionJob(Source.WATCHER, fileName, node, format, true, null, size, null);
        job.setStatus(Status.REJECTED);
        job.setReasonCode(reasonCode);
        job.setErrorMessage(clip(detail));
        job.setSourcePath(sourceRelative);
        job.setFinishedAt(LocalDateTime.now(clock));
        return jobs.save(job);
    }

    /** The claimed file is in processing/: hand it to the dispatcher. */
    @Transactional
    public void claimed(Long jobId) {
        IngestionJob job = jobs.findById(jobId).orElseThrow();
        if (job.getStatus() == Status.CLAIMING) {
            job.setStatus(Status.QUEUED);
            jobs.save(job);
        }
    }

    /** The file could not be moved: forget the claim (the file stays where it was and is retried next scan). */
    @Transactional
    public void abandonClaim(Long jobId) {
        jobs.findById(jobId).filter(j -> j.getStatus() == Status.CLAIMING).ifPresent(jobs::delete);
    }

    @Transactional
    public void archived(Long jobId, String archivePath) {
        jobs.findById(jobId).ifPresent(j -> {
            j.setArchivePath(archivePath);
            jobs.save(j);
        });
    }

    @Transactional
    public void fail(Long jobId, String reasonCode, String message) {
        jobs.findById(jobId).ifPresent(j -> {
            j.setStatus(Status.FAILED);
            j.setReasonCode(reasonCode);
            j.setErrorMessage(clip(message));
            j.setFinishedAt(LocalDateTime.now(clock));
            jobs.save(j);
        });
    }

    /** A new attempt at content whose previous job failed starts where that job stopped (no duplicates). */
    private void continueFailedAttempt(IngestionJob job) {
        jobs.findFirstByChecksumSha256AndServerNameAndStatusInOrderByIdDesc(job.getChecksumSha256(), job.getServerName(),
                EnumSet.of(Status.FAILED))
            .ifPresent(previous -> {
                job.setLinesRead(previous.getLinesRead());
                job.setProcessedBytes(previous.getProcessedBytes());
                job.setStartOffset(previous.getProcessedBytes());
                job.setIngestedCount(previous.getIngestedCount());
                job.setFilteredCount(previous.getFilteredCount());
                job.setSkippedCount(previous.getSkippedCount());
                job.setRedactedCount(previous.getRedactedCount());
                job.setFutureDatedCount(previous.getFutureDatedCount());
                job.setHistoricalErrorCount(previous.getHistoricalErrorCount());
            });
    }

    private static String clip(String s) {
        return s == null || s.length() <= 500 ? s : s.substring(0, 500);
    }
}
