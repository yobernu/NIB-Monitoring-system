package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.IngestionJob.Source;
import com.nibbank.monitor.entity.IngestionJob.Status;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.service.LogIngestionService;
import com.nibbank.monitor.service.LogIngestionService.IngestionInterruptedException;
import com.nibbank.monitor.service.RuleAlertPublisher;
import com.nibbank.monitor.service.parser.NodeContext;
import com.nibbank.monitor.service.watcher.FileInspector;
import com.nibbank.monitor.service.watcher.WatchFilePolicy;
import com.nibbank.monitor.service.watcher.WatchFolderLayout;
import com.nibbank.monitor.service.watcher.WatchFolders;
import com.nibbank.monitor.util.LogSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Executes one ingestion job on the calling worker thread and records the outcome — it never throws:
 * <ul>
 *   <li><b>COMPLETED</b>; back-filled failures summarised in one alert;</li>
 *   <li><b>REJECTED</b> when the file is not in the node's format or the node is gone (nothing committed);</li>
 *   <li><b>RETRYING</b> on a transient database error, with back-off 30 s, 1, 2, 4 … 30 min; after
 *       {@value #MAX_ATTEMPTS} attempts <b>FAILED</b>. A retry resumes after the last committed chunk;</li>
 *   <li><b>FAILED</b> on anything else (unreadable file, unexpected error).</li>
 * </ul>
 * An interrupted run (shutdown) stays RUNNING and is re-queued by the dispatcher. When a job is final, an upload's
 * spool copy is deleted and a watcher file is moved to {@code processed|failed|rejected/<node>/<jobId>_<name>}.
 * Watcher jobs that fail or are rejected raise a de-duplicated alert per node.
 */
@Component
public class IngestionJobRunner {

    private static final Logger log = LoggerFactory.getLogger(IngestionJobRunner.class);
    static final int MAX_ATTEMPTS = 8;
    static final Duration FIRST_BACKOFF = Duration.ofSeconds(30);
    static final Duration MAX_BACKOFF = Duration.ofMinutes(30);

    private final IngestionJobRepository jobs;
    private final LogIngestionService ingestion;
    private final RuleAlertPublisher alerts;
    private final WatchFolders folders;
    private final Clock clock;

    public IngestionJobRunner(IngestionJobRepository jobs, LogIngestionService ingestion, RuleAlertPublisher alerts,
                              WatchFolders folders, Clock clock) {
        this.jobs = jobs;
        this.ingestion = ingestion;
        this.alerts = alerts;
        this.folders = folders;
        this.clock = clock;
    }

    public IngestionJob run(Long jobId) {
        IngestionJob job = jobs.findById(jobId).orElse(null);
        if (job == null || job.getStatus().isTerminal()) {
            return job;
        }
        if (job.getStatus() != Status.RUNNING) {
            job.setStatus(Status.RUNNING);
            if (job.getStartedAt() == null) {
                job.setStartedAt(now());
            }
            job = jobs.save(job);
        }
        Path source = job.getSpoolPath() == null ? null : Path.of(job.getSpoolPath());
        IngestionJob result;
        try {
            result = execute(job, source);
        } catch (IngestionInterruptedException e) {
            log.warn("Ingestion job {} interrupted at line {}; it resumes after the restart", jobId,
                jobs.findById(jobId).map(IngestionJob::getLinesRead).orElse(0L));
            return jobs.findById(jobId).orElse(job);
        } catch (RuntimeException e) {
            // The outcome itself could not be recorded (database down): the dispatcher re-queues the RUNNING job
            log.error("Ingestion job {}: the outcome could not be recorded", jobId, e);
            return job;
        }
        if (result.getStatus().isTerminal()) {
            dispose(result, source);
        }
        return result;
    }

    private IngestionJob execute(IngestionJob job, Path source) {
        Long jobId = job.getId();
        try {
            if (source == null || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
                return fail(jobId, "SOURCE_MISSING", "Ingestion failed: the file to ingest is no longer available.");
            }
            Optional<NodeContext> node = ingestion.registeredNode(job.getServerName(), job.getLogFormat());
            if (node.isEmpty()) {
                return reject(jobId, "NODE_NOT_REGISTERED", "The node '" + job.getServerName() + "' is no longer registered.");
            }
            boolean gzip = WatchFilePolicy.isGzip(job.getFileName());
            try (InputStream in = FileInspector.openContent(source, gzip, folders.maxFileBytes(), folders.maxGzipRatio())) {
                ingestion.ingest(in, node.get(), job.isOnline(), jobId, job.getLinesRead(), job.getProcessedBytes());
            }
            IngestionJob done = finish(jobId, Status.COMPLETED, null, null);
            summariseBackfill(done);
            log.info("Ingestion job {} completed: {} stored, {} filtered, {} skipped, {} redacted ({} lines, {} bytes)", jobId,
                done.getIngestedCount(), done.getFilteredCount(), done.getSkippedCount(), done.getRedactedCount(),
                done.getLinesRead(), done.getProcessedBytes());
            return done;
        } catch (FormatMismatchException e) {
            log.warn("Ingestion job {} rejected: {}", jobId, LogSanitizer.clean(e.getMessage()));
            return reject(jobId, e.reasonCode(), e.getMessage());
        } catch (BoundedGzipInputStream.LimitExceededException e) {
            return reject(jobId, BoundedGzipInputStream.LimitExceededException.GZIP_LIMIT, "Refused: " + e.getMessage() + ".");
        } catch (IngestionInterruptedException e) {
            throw e;
        } catch (TransientDataAccessException | DataAccessResourceFailureException | RecoverableDataAccessException
                 | CannotCreateTransactionException e) {
            return retryOrFail(jobId, e);
        } catch (IOException e) {
            log.error("Ingestion job {}: the file could not be read", jobId, e);
            return fail(jobId, "FILE_UNREADABLE", "The file could not be read.");
        } catch (IllegalStateException e) {
            log.error("Ingestion job {} failed", jobId, e);
            return fail(jobId, "INGESTION_ERROR", "Ingestion failed: " + e.getMessage() + ".");
        } catch (RuntimeException e) {
            log.error("Ingestion job {} failed unexpectedly", jobId, e);
            return fail(jobId, "INTERNAL_ERROR", "Ingestion failed unexpectedly; see the server log. Retry the job to continue where it stopped.");
        }
    }

    private IngestionJob retryOrFail(Long jobId, RuntimeException cause) {
        IngestionJob job = jobs.findById(jobId).orElseThrow(() -> cause);
        int attempts = job.getAttempts() + 1;
        job.setAttempts(attempts);
        if (attempts >= MAX_ATTEMPTS) {
            jobs.save(job);
            log.error("Ingestion job {} failed after {} attempts: database unavailable", jobId, attempts, cause);
            return fail(jobId, "DATABASE_UNAVAILABLE", "The database was unavailable for " + attempts
                + " attempts. Retry the job to continue where it stopped.");
        }
        Duration backoff = backoff(attempts);
        job.setStatus(Status.RETRYING);
        job.setNextRetryAt(now().plus(backoff));
        job.setReasonCode("DATABASE_UNAVAILABLE");
        job.setErrorMessage("The database was unavailable; attempt " + attempts + " of " + MAX_ATTEMPTS
            + " resumes at " + job.getNextRetryAt().withNano(0) + ".");
        log.warn("Ingestion job {}: transient database error ({}); retry {} in {}s", jobId, cause.getClass().getSimpleName(),
            attempts, backoff.toSeconds());
        return jobs.save(job);
    }

    static Duration backoff(int attempts) {
        Duration d = FIRST_BACKOFF.multipliedBy(1L << Math.min(attempts - 1, 10));
        return d.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : d;
    }

    IngestionJob finish(Long jobId, Status status, String reasonCode, String error) {
        IngestionJob job = jobs.findById(jobId).orElseThrow();
        job.setStatus(status);
        job.setFinishedAt(now());
        job.setNextRetryAt(null);
        job.setReasonCode(reasonCode);
        job.setErrorMessage(error == null ? null : error.length() > 500 ? error.substring(0, 500) : error);
        if (status == Status.COMPLETED) {
            job.setPrefixLength(job.getProcessedBytes());
            job.setPrefixSha256(job.getChecksumSha256());
        } else if (status == Status.FAILED) {
            fingerprintCommittedPrefix(job);
        }
        return jobs.save(job);
    }

    /**
     * A failed job keeps the fingerprint of the content it committed, so a later, longer delivery of the same log
     * continues exactly after it (append detection) instead of storing that part twice.
     */
    private void fingerprintCommittedPrefix(IngestionJob job) {
        long committed = job.getProcessedBytes();
        Path source = job.getSpoolPath() == null ? null : Path.of(job.getSpoolPath());
        if (committed <= 0 || source == null || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (InputStream in = FileInspector.openContent(source, WatchFilePolicy.isGzip(job.getFileName()),
                folders.maxFileBytes(), folders.maxGzipRatio())) {
            FileInspector.Fingerprint fp = FileInspector.fingerprint(in, java.util.Set.of(committed));
            String digest = fp.prefixDigests().get(committed);
            if (digest != null) {
                job.setPrefixLength(committed);
                job.setPrefixSha256(digest);
            }
        } catch (IOException e) {
            log.warn("Job {}: the committed prefix could not be fingerprinted: {}", job.getId(), e.getMessage());
        }
    }

    private IngestionJob reject(Long jobId, String reasonCode, String message) {
        IngestionJob job = finish(jobId, Status.REJECTED, reasonCode, message);
        if (job.getSource() == Source.WATCHER) {
            alerts.raise("INGESTION_REJECTED:" + node(job), AlertSeverity.MEDIUM, node(job), null, null,
                "[File rejected] " + job.getFileName() + " (" + reasonCode + ")",
                "Watcher file '" + job.getFileName() + "' (job #" + job.getId() + ") was not ingested: " + message);
        }
        return job;
    }

    private IngestionJob fail(Long jobId, String reasonCode, String message) {
        IngestionJob job = finish(jobId, Status.FAILED, reasonCode, message);
        if (job.getSource() == Source.WATCHER) {
            alerts.raise("INGESTION_FAILED:" + node(job), AlertSeverity.HIGH, node(job), null, null,
                "[Ingestion failed] " + job.getFileName() + " (" + reasonCode + ")",
                "Watcher file '" + job.getFileName() + "' (job #" + job.getId() + ") failed after " + job.getLinesRead()
                    + " lines: " + message + " The file is kept in failed/ and can be retried.");
        }
        return job;
    }

    /** Failures older than the live window raised no alerts while ingesting; one alert tells operators they exist. */
    private void summariseBackfill(IngestionJob job) {
        long n = job.getHistoricalErrorCount();
        if (n == 0) {
            return;
        }
        alerts.raise("BACKFILL:" + job.getId(), AlertSeverity.MEDIUM, job.getServerName(), null, null,
            "[Back-filled errors] " + n + " ERROR/CRITICAL entr" + (n == 1 ? "y" : "ies") + " in " + job.getFileName(),
            "Ingestion job #" + job.getId() + " for " + job.getServerName() + " stored " + n + " ERROR/CRITICAL entr"
                + (n == 1 ? "y" : "ies") + " older than the live alert window. They did not raise individual alerts; "
                + "review them on the Logs page (node " + job.getServerName() + ", level ERROR or CRITICAL).");
    }

    /** Uploads: delete the private spool copy. Watcher files: archive next to the other outcomes of the node. */
    private void dispose(IngestionJob job, Path source) {
        if (source == null) {
            return;
        }
        if (job.getSource() == Source.UPLOAD) {
            IngestionJobService.deleteQuietly(source);
            return;
        }
        archive(job, source);
    }

    /** Moves a final watcher file to processed|failed|rejected|duplicates/<node>/ and records where. */
    public void archive(IngestionJob job, Path source) {
        Optional<WatchFolderLayout> layout = WatchFolderLayout.ofClaimed(source);
        if (layout.isEmpty() || !Files.exists(source, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        String bucket = switch (job.getStatus()) {
            case COMPLETED -> WatchFolderLayout.PROCESSED;
            case REJECTED -> WatchFolderLayout.REJECTED;
            case DUPLICATE -> WatchFolderLayout.DUPLICATES;
            default -> WatchFolderLayout.FAILED;
        };
        Path target = layout.get().archiveTarget(bucket, job.getServerName(), job.getId(), job.getFileName());
        try {
            WatchFolderLayout.moveAtomically(source, target);
            IngestionJob fresh = jobs.findById(job.getId()).orElse(job);
            fresh.setArchivePath(target.toString());
            jobs.save(fresh);
        } catch (IOException e) {
            log.error("Job {}: could not archive the file to {}/: {}", job.getId(), bucket, e.getMessage());
        }
    }

    private static String node(IngestionJob job) {
        return job.getServerName() == null ? WatchFolderLayout.UNROUTED : job.getServerName();
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
