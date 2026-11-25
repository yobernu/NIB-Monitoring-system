package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.IngestionJob.Source;
import com.nibbank.monitor.entity.IngestionJob.Status;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.service.LogIngestionService;
import com.nibbank.monitor.service.RuleAlertPublisher;
import com.nibbank.monitor.service.LogIngestionService.IngestionInterruptedException;
import com.nibbank.monitor.service.parser.NodeContext;
import com.nibbank.monitor.util.LogSanitizer;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Ingestion jobs (FR-1.1 / FR-1.2, NFR-2.1).
 * <ul>
 *   <li><b>Uploads</b> are copied to a private spool directory, checksummed and queued; the HTTP request
 *       returns 202 immediately and a background worker ingests the file.</li>
 *   <li><b>Watcher</b> files are run synchronously by the watcher thread but tracked the same way.</li>
 *   <li>The same file (SHA-256) is never ingested twice for the same node: 409 while queued, running or
 *       completed. Re-submitting a file whose earlier job FAILED continues where that job stopped.</li>
 *   <li>After a crash or restart, unfinished uploads are re-queued and resume after their last committed chunk.</li>
 * </ul>
 * Spooled copies contain customer data and are deleted as soon as their job finishes.
 */
@Service
public class IngestionJobService {

    private static final Logger log = LoggerFactory.getLogger(IngestionJobService.class);
    private static final Logger securityAudit = LoggerFactory.getLogger("SECURITY_AUDIT");

    static final Set<Status> ACTIVE = EnumSet.of(Status.QUEUED, Status.RUNNING);
    static final Set<Status> BLOCKS_DUPLICATE = EnumSet.of(Status.QUEUED, Status.RUNNING, Status.COMPLETED);
    private static final String SPOOL_PREFIX = "upload-";

    private final IngestionJobRepository jobs;
    private final LogIngestionService ingestion;
    private final RuleAlertPublisher alerts;
    private final Path spoolDir;
    private final int maxQueuedUploads;
    private final ThreadPoolExecutor executor;
    private final Object submitLock = new Object();

    public IngestionJobService(IngestionJobRepository jobs,
                               LogIngestionService ingestion,
                               RuleAlertPublisher alerts,
                               @Value("${nib.ingestion.spool-dir:./data/spool}") String spoolDir,
                               @Value("${nib.ingestion.workers:1}") int workers,
                               @Value("${nib.ingestion.max-queued-uploads:20}") int maxQueuedUploads) {
        this.jobs = jobs;
        this.ingestion = ingestion;
        this.alerts = alerts;
        this.spoolDir = Paths.get(spoolDir).toAbsolutePath().normalize();
        this.maxQueuedUploads = Math.max(1, maxQueuedUploads);
        int threads = Math.max(1, workers);
        AtomicInteger seq = new AtomicInteger();
        this.executor = new ThreadPoolExecutor(threads, threads, 60, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(this.maxQueuedUploads + threads),
            r -> {
                Thread t = new Thread(r, "ingest-" + seq.incrementAndGet());
                t.setDaemon(true);
                return t;
            });
    }

    // ------------------------------------------------------------------ uploads

    /** Validated upload → spooled, de-duplicated, queued. The caller has checked type and target node. */
    public IngestionJob submitUpload(MultipartFile file, String serverName, String logFormat, String username) {
        String fileName = safeFileName(file.getOriginalFilename());
        Path spool = null;
        boolean handedOver = false;
        try {
            spool = createSpoolFile();
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, spool, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            long size = Files.size(spool);
            if (size == 0) {
                throw ApiException.badRequest("Uploaded file is empty or missing");
            }
            String checksum = sha256(spool);
            IngestionJob job;
            synchronized (submitLock) {
                Optional<IngestionJob> duplicate = jobs.findFirstByChecksumSha256AndServerNameAndStatusInOrderByIdDesc(
                    checksum, serverName, BLOCKS_DUPLICATE);
                if (duplicate.isPresent()) {
                    IngestionJob d = duplicate.get();
                    throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_FILE",
                        "This file was already " + (d.getStatus() == Status.COMPLETED ? "ingested" : "submitted")
                            + " for " + serverName + " (job #" + d.getId() + ", " + d.getStatus().name().toLowerCase() + ").");
                }
                if (jobs.countBySourceAndStatusIn(Source.UPLOAD, ACTIVE) >= maxQueuedUploads) {
                    throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "INGESTION_QUEUE_FULL",
                        "The ingestion queue is full (" + maxQueuedUploads + " files waiting). Try again in a few minutes.");
                }
                job = new IngestionJob(Source.UPLOAD, fileName, serverName, logFormat, true, checksum, size, username);
                job.setSpoolPath(spool.toString());
                continueFailedAttempt(job);
                job = jobs.save(job);
                handedOver = true;
            }
            enqueue(job.getId());
            securityAudit.info("LOG_UPLOAD_QUEUED user={} job={} server={} file={} bytes={} sha256={}",
                LogSanitizer.clean(username), job.getId(), serverName, LogSanitizer.clean(fileName), size, checksum);
            return job;
        } catch (IOException e) {
            log.error("Could not spool upload '{}'", LogSanitizer.clean(fileName), e);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "UPLOAD_STORAGE_ERROR", "The file could not be stored for processing.");
        } finally {
            if (!handedOver) {
                deleteQuietly(spool);
            }
        }
    }

    private void enqueue(Long jobId) {
        try {
            executor.execute(() -> run(jobId));
        } catch (RejectedExecutionException e) {
            finish(jobId, Status.FAILED, "The ingestion queue was full; upload the file again.");
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "INGESTION_QUEUE_FULL",
                "The ingestion queue is full. Try again in a few minutes.");
        }
    }

    // ------------------------------------------------------------------ watcher

    public Optional<IngestionJob> findBlockingDuplicate(String checksum, String serverName) {
        return jobs.findFirstByChecksumSha256AndServerNameAndStatusInOrderByIdDesc(checksum, serverName, BLOCKS_DUPLICATE);
    }

    /** Registers a watcher file that has been claimed (moved into the watcher's processing folder). */
    public IngestionJob createWatcherJob(String fileName, String serverName, String logFormat, String checksum,
                                         long size, Path claimedFile) {
        IngestionJob job = new IngestionJob(Source.WATCHER, safeFileName(fileName), serverName, logFormat, true, checksum, size, null);
        job.setSpoolPath(claimedFile.toAbsolutePath().toString());
        continueFailedAttempt(job);
        return jobs.save(job);
    }

    public List<IngestionJob> unfinishedWatcherJobs() {
        return jobs.findBySourceAndStatusInOrderByIdAsc(Source.WATCHER, ACTIVE);
    }

    // ------------------------------------------------------------------ execution

    /**
     * Runs (or resumes) a job on the calling thread. Never throws: the outcome is recorded on the job.
     * An interrupted run (shutdown) stays RUNNING so that it resumes after the restart.
     */
    public IngestionJob run(Long jobId) {
        IngestionJob job = jobs.findById(jobId).orElse(null);
        if (job == null || job.getStatus().isTerminal()) {
            return job;
        }
        job.setStatus(Status.RUNNING);
        if (job.getStartedAt() == null) {
            job.setStartedAt(LocalDateTime.now());
        }
        job = jobs.save(job);
        Path source = job.getSpoolPath() == null ? null : Paths.get(job.getSpoolPath());
        IngestionJob result;
        try {
            if (source == null || !Files.isReadable(source)) {
                throw new IllegalStateException("source file is no longer available");
            }
            NodeContext node = ingestion.registeredNode(job.getServerName(), job.getLogFormat()).orElse(null);
            if (node == null) {
                result = reject(jobId, "NODE_NOT_REGISTERED", "The node '" + job.getServerName() + "' is no longer registered.");
                cleanUp(result, source);
                return result;
            }
            try (InputStream in = Files.newInputStream(source)) {
                ingestion.ingest(in, node, job.isOnline(), job.getId(), job.getLinesRead(), job.getProcessedBytes());
            }
            result = finish(jobId, Status.COMPLETED, null);
            summariseBackfill(result);
            log.info("Ingestion job {} completed: {} stored, {} filtered, {} skipped, {} redacted ({} lines, {} bytes)", jobId,
                result.getIngestedCount(), result.getFilteredCount(), result.getSkippedCount(), result.getRedactedCount(),
                result.getLinesRead(), result.getProcessedBytes());
        } catch (FormatMismatchException e) {
            log.warn("Ingestion job {} rejected: {}", jobId, LogSanitizer.clean(e.getMessage()));
            result = reject(jobId, e.reasonCode(), e.getMessage());
        } catch (IngestionInterruptedException e) {
            log.warn("Ingestion job {} interrupted at line {}; it will resume after restart", jobId,
                jobs.findById(jobId).map(IngestionJob::getLinesRead).orElse(0L));
            return jobs.findById(jobId).orElse(job);
        } catch (Exception e) {
            log.error("Ingestion job {} failed", jobId, e);
            result = finish(jobId, Status.FAILED, failureMessage(e));
        }
        cleanUp(result, source);
        return result;
    }

    /** Failures older than the live window raised no alerts while ingesting; one alert tells operators they exist. */
    private void summariseBackfill(IngestionJob job) {
        long n = job.getHistoricalErrorCount();
        if (n == 0 || alerts == null) {
            return;
        }
        alerts.raise("BACKFILL:" + job.getId(), AlertSeverity.MEDIUM, job.getServerName(), null, null,
            "[Back-filled errors] " + n + " ERROR/CRITICAL entr" + (n == 1 ? "y" : "ies") + " in " + job.getFileName(),
            "Ingestion job #" + job.getId() + " for " + job.getServerName() + " stored " + n + " ERROR/CRITICAL entr"
                + (n == 1 ? "y" : "ies") + " older than the live alert window. They did not raise individual alerts; "
                + "review them on the Logs page (node " + job.getServerName() + ", level ERROR or CRITICAL).");
    }

    private static void cleanUp(IngestionJob result, Path source) {
        if (result.getSource() == Source.UPLOAD) {
            deleteQuietly(source);
        }
    }

    IngestionJob finish(Long jobId, Status status, String error) {
        IngestionJob job = jobs.findById(jobId).orElseThrow();
        job.setStatus(status);
        job.setFinishedAt(LocalDateTime.now());
        job.setErrorMessage(error == null ? null : error.length() > 500 ? error.substring(0, 500) : error);
        return jobs.save(job);
    }

    /** Not ingested (nothing of the file was committed); {@code reasonCode} tells the operator why. */
    IngestionJob reject(Long jobId, String reasonCode, String message) {
        IngestionJob job = jobs.findById(jobId).orElseThrow();
        job.setReasonCode(reasonCode);
        jobs.save(job);
        return finish(jobId, Status.REJECTED, message);
    }

    private static String failureMessage(Exception e) {
        if (e instanceof DataAccessResourceFailureException) {
            return "The database was unavailable. Submit the file again to continue where it stopped.";
        }
        if (e instanceof IllegalStateException && e.getMessage() != null) {
            return "Ingestion failed: " + e.getMessage() + ".";
        }
        if (e instanceof IOException) {
            return "The file could not be read.";
        }
        return "Ingestion failed unexpectedly; see the server log. Submit the file again to continue where it stopped.";
    }

    /** A new attempt at a file whose previous job failed starts where that job stopped (no duplicates). */
    private void continueFailedAttempt(IngestionJob job) {
        jobs.findFirstByChecksumSha256AndServerNameAndStatusInOrderByIdDesc(job.getChecksumSha256(), job.getServerName(),
                EnumSet.of(Status.FAILED))
            .ifPresent(previous -> {
                job.setLinesRead(previous.getLinesRead());
                job.setProcessedBytes(previous.getProcessedBytes());
                job.setIngestedCount(previous.getIngestedCount());
                job.setFilteredCount(previous.getFilteredCount());
                job.setSkippedCount(previous.getSkippedCount());
            });
    }

    // ------------------------------------------------------------------ queries

    public IngestionJob get(Long id) {
        return jobs.findById(id).orElseThrow(() -> ApiException.notFound("Ingestion job not found"));
    }

    public Page<IngestionJob> list(int page, int size, Status status) {
        PageRequest pageable = PageRequest.of(page, size);
        return status == null ? jobs.findAllByOrderByIdDesc(pageable) : jobs.findByStatusOrderByIdDesc(status, pageable);
    }

    // ------------------------------------------------------------------ health

    /** Operational view for the actuator health check (details are shown to administrators only). */
    public record HealthSnapshot(boolean spoolWritable, boolean workerAvailable, long queuedUploads, long runningJobs,
                                 int workerQueueDepth) {
    }

    public HealthSnapshot healthSnapshot() {
        boolean writable;
        try {
            Files.createDirectories(spoolDir);
            writable = Files.isWritable(spoolDir);
        } catch (IOException | SecurityException e) {
            writable = false;
        }
        return new HealthSnapshot(writable, !executor.isShutdown(),
            jobs.countBySourceAndStatusIn(Source.UPLOAD, EnumSet.of(Status.QUEUED)),
            jobs.countBySourceAndStatusIn(Source.UPLOAD, EnumSet.of(Status.RUNNING))
                + jobs.countBySourceAndStatusIn(Source.WATCHER, EnumSet.of(Status.RUNNING)),
            executor.getQueue().size());
    }

    // ------------------------------------------------------------------ lifecycle

    /** Re-queues uploads left QUEUED/RUNNING by a crash or restart and removes orphaned spool files. */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverUnfinishedUploads() {
        Set<Path> referenced = new HashSet<>();
        for (IngestionJob job : jobs.findBySourceAndStatusInOrderByIdAsc(Source.UPLOAD, ACTIVE)) {
            Path spool = job.getSpoolPath() == null ? null : Paths.get(job.getSpoolPath());
            if (spool != null && Files.isReadable(spool)) {
                referenced.add(spool.toAbsolutePath().normalize());
                log.info("Resuming ingestion job {} ('{}') from line {}", job.getId(), LogSanitizer.clean(job.getFileName()), job.getLinesRead());
                try {
                    executor.execute(() -> run(job.getId()));
                } catch (RejectedExecutionException e) {
                    finish(job.getId(), Status.FAILED, "Could not be resumed after restart; upload the file again.");
                }
            } else {
                finish(job.getId(), Status.FAILED, "Interrupted by a restart and the uploaded copy is gone; upload the file again.");
            }
        }
        if (Files.isDirectory(spoolDir)) {
            try (Stream<Path> files = Files.list(spoolDir)) {
                files.filter(p -> p.getFileName().toString().startsWith(SPOOL_PREFIX))
                    .filter(p -> !referenced.contains(p.toAbsolutePath().normalize()))
                    .forEach(IngestionJobService::deleteQuietly);
            } catch (IOException e) {
                log.warn("Could not clean the upload spool directory: {}", e.getMessage());
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow(); // running jobs stop between chunks and resume after restart
    }

    // ------------------------------------------------------------------ helpers

    private Path createSpoolFile() throws IOException {
        Files.createDirectories(spoolDir);
        Path spool = spoolDir.resolve(SPOOL_PREFIX + UUID.randomUUID() + ".part");
        try {
            Files.createFile(spool, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException e) {
            Files.createFile(spool); // non-POSIX file system (Windows): directory ACLs apply
        }
        return spool;
    }

    public static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) {
                digest.update(buffer, 0, n);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /** Display name only: path components and control characters removed, at most 255 characters. */
    public static String safeFileName(String original) {
        String name = original == null ? "" : original;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        name = LogSanitizer.clean(name.substring(slash + 1)).trim();
        if (name.isEmpty()) {
            name = "upload.log";
        }
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    static void deleteQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("Could not delete spooled file {}: {}", path.getFileName(), e.getMessage());
        }
    }
}
