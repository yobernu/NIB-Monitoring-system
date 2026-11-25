package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.IngestionJob.Source;
import com.nibbank.monitor.entity.IngestionJob.Status;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.util.LogSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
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
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Ingestion jobs (FR-1.1 / FR-1.2, NFR-2.1) — the façade used by the API.
 * <ul>
 *   <li><b>Uploads</b> are copied to a private spool directory, checksummed and registered as QUEUED jobs
 *       ({@link IngestionJobRegistry}); the HTTP request returns 202 at once and the {@link IngestionDispatcher}
 *       runs the job ({@link IngestionJobRunner}).</li>
 *   <li>The same content is never ingested twice for the same node: 409 while pending or completed. Content whose
 *       earlier job FAILED continues where that job stopped.</li>
 *   <li>Watcher files are registered by the folder watcher through the same registry and run by the same dispatcher.</li>
 * </ul>
 * Spooled copies contain customer data and are deleted as soon as their job is final.
 */
@Service
public class IngestionJobService {

    private static final Logger log = LoggerFactory.getLogger(IngestionJobService.class);
    private static final Logger securityAudit = LoggerFactory.getLogger("SECURITY_AUDIT");
    private static final String SPOOL_PREFIX = "upload-";

    private final IngestionJobRepository jobs;
    private final IngestionJobRegistry registry;
    private final IngestionDispatcher dispatcher;
    private final Path spoolDir;
    private final int maxQueuedUploads;

    public IngestionJobService(IngestionJobRepository jobs,
                               IngestionJobRegistry registry,
                               IngestionDispatcher dispatcher,
                               @Value("${nib.ingestion.spool-dir:./data/spool}") String spoolDir,
                               @Value("${nib.ingestion.max-queued-uploads:20}") int maxQueuedUploads) {
        this.jobs = jobs;
        this.registry = registry;
        this.dispatcher = dispatcher;
        this.spoolDir = Paths.get(spoolDir).toAbsolutePath().normalize();
        this.maxQueuedUploads = Math.max(1, maxQueuedUploads);
    }

    // ------------------------------------------------------------------ uploads

    /** Validated upload → spooled, de-duplicated, queued. The caller has checked the type and the target node. */
    public IngestionJob submitUpload(MultipartFile file, String serverName, String logFormat, String username) {
        String fileName = safeFileName(file.getOriginalFilename());
        Path spool = null;
        boolean handedOver = false;
        try {
            spool = createSpoolFile();
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, spool, StandardCopyOption.REPLACE_EXISTING);
            }
            long size = Files.size(spool);
            if (size == 0) {
                throw ApiException.badRequest("Uploaded file is empty or missing");
            }
            com.nibbank.monitor.service.watcher.FileInspector.Fingerprint fp;
            try (InputStream content = Files.newInputStream(spool)) {
                fp = com.nibbank.monitor.service.watcher.FileInspector.fingerprint(content, registry.candidatePrefixLengths(serverName));
            }
            String checksum = fp.sha256();
            IngestionJob job = registry.registerUpload(fileName, serverName, logFormat, checksum, size, spool.toString(),
                username, maxQueuedUploads, fp.prefixDigests());
            handedOver = true;
            dispatcher.wakeUp();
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
                                 int workers, int busyWorkers, long retrying) {
    }

    public HealthSnapshot healthSnapshot() {
        boolean writable;
        try {
            Files.createDirectories(spoolDir);
            writable = Files.isWritable(spoolDir);
        } catch (IOException | SecurityException e) {
            writable = false;
        }
        IngestionDispatcher.Snapshot d = dispatcher.snapshot();
        return new HealthSnapshot(writable, d.available(),
            jobs.countBySourceAndStatusIn(Source.UPLOAD, EnumSet.of(Status.QUEUED)),
            jobs.countByStatus(Status.RUNNING), d.workers(), d.busy(), jobs.countByStatus(Status.RETRYING));
    }

    // ------------------------------------------------------------------ lifecycle

    /** Removes spool files no pending upload job refers to (left by a crash between spooling and registering). */
    @EventListener(ApplicationReadyEvent.class)
    public void cleanOrphanedSpoolFiles() {
        if (!Files.isDirectory(spoolDir)) {
            return;
        }
        Set<Path> referenced = new HashSet<>();
        for (IngestionJob job : jobs.findBySourceAndStatusInOrderByIdAsc(Source.UPLOAD,
                EnumSet.of(Status.QUEUED, Status.RUNNING, Status.RETRYING))) {
            if (job.getSpoolPath() != null) {
                referenced.add(Paths.get(job.getSpoolPath()).toAbsolutePath().normalize());
            }
        }
        try (Stream<Path> files = Files.list(spoolDir)) {
            files.filter(p -> p.getFileName().toString().startsWith(SPOOL_PREFIX))
                .filter(p -> !referenced.contains(p.toAbsolutePath().normalize()))
                .forEach(IngestionJobService::deleteQuietly);
        } catch (IOException e) {
            log.warn("Could not clean the upload spool directory: {}", e.getMessage());
        }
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
