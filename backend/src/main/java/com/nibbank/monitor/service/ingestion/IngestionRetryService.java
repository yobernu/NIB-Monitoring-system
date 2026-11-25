package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.IngestionJob.Source;
import com.nibbank.monitor.entity.IngestionJob.Status;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.watcher.FileInspector;
import com.nibbank.monitor.service.watcher.NodeRouter;
import com.nibbank.monitor.service.watcher.WatchFilePolicy;
import com.nibbank.monitor.service.watcher.WatchFolderLayout;
import com.nibbank.monitor.service.watcher.WatchFolders;
import com.nibbank.monitor.util.LogSanitizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

/**
 * Operator retry of a watcher file that FAILED, or was REJECTED for a reason an operator can fix (unknown or
 * ambiguous node, wrong node format, node removed). The retry is a new job pointing at the old one
 * ({@code retry_of_job_id}); a failed file continues after its last committed chunk, so nothing is stored twice.
 * <p>
 * Safety: the file is taken only from the job's own server-side archive path, which must lie in a configured watch
 * folder's {@code failed/} or {@code rejected/} folder; it is re-inspected (links, size, content) before it is
 * claimed again. Uploads are not kept after their job, so a failed upload has to be uploaded again (it then
 * continues where it stopped).
 */
@Service
public class IngestionRetryService {

    private static final Logger log = LoggerFactory.getLogger(IngestionRetryService.class);
    private static final Logger securityAudit = LoggerFactory.getLogger("SECURITY_AUDIT");

    /** Rejections an operator can resolve; the others (unsafe or unusable files) are final. */
    public static final Set<String> RETRYABLE_REJECTIONS = Set.of(NodeRouter.UNKNOWN_NODE, NodeRouter.AMBIGUOUS_NODE,
        FormatMismatchException.FORMAT_MISMATCH, FormatMismatchException.UNSUPPORTED_FORMAT, "NODE_NOT_REGISTERED");
    /** Rejections where the operator chooses the node. */
    public static final Set<String> NODE_CHOICE = Set.of(NodeRouter.UNKNOWN_NODE, NodeRouter.AMBIGUOUS_NODE);

    private final IngestionJobRepository jobs;
    private final ServerNodeRepository nodes;
    private final IngestionJobRegistry registry;
    private final IngestionDispatcher dispatcher;
    private final WatchFolders folders;

    public IngestionRetryService(IngestionJobRepository jobs, ServerNodeRepository nodes, IngestionJobRegistry registry,
                                 IngestionDispatcher dispatcher, WatchFolders folders) {
        this.jobs = jobs;
        this.nodes = nodes;
        this.registry = registry;
        this.dispatcher = dispatcher;
        this.folders = folders;
    }

    private static boolean fixable(String reasonCode) {
        return reasonCode != null && RETRYABLE_REJECTIONS.contains(reasonCode);
    }

    /** The operator must choose the node (Set.of rejects null look-ups, so check first). */
    public static boolean needsNodeChoice(String reasonCode) {
        return reasonCode != null && NODE_CHOICE.contains(reasonCode);
    }

    /** True when {@link #retry} would accept the job (ignoring the file check), for the jobs list. */
    public static boolean isRetryable(IngestionJob job) {
        if (job.getSource() != Source.WATCHER || job.getArchivePath() == null) {
            return false;
        }
        return job.getStatus() == Status.FAILED
            || (job.getStatus() == Status.REJECTED && fixable(job.getReasonCode()));
    }

    public synchronized IngestionJob retry(Long jobId, String requestedNode, String username) {
        IngestionJob job = jobs.findById(jobId).orElseThrow(() -> ApiException.notFound("Ingestion job not found"));
        if (job.getSource() == Source.UPLOAD) {
            throw new ApiException(HttpStatus.CONFLICT, job.getStatus() == Status.FAILED ? "RE_UPLOAD_REQUIRED" : "JOB_NOT_RETRYABLE",
                job.getStatus() == Status.FAILED
                    ? "Uploaded copies are deleted when their job ends; upload the file again — it continues where it stopped."
                    : "Only failed or rejected folder deliveries can be retried.");
        }
        boolean failed = job.getStatus() == Status.FAILED;
        boolean fixableRejection = job.getStatus() == Status.REJECTED && fixable(job.getReasonCode());
        if (!failed && !fixableRejection) {
            throw new ApiException(HttpStatus.CONFLICT, "JOB_NOT_RETRYABLE", job.getStatus() == Status.REJECTED
                ? "This file was refused for a reason a retry cannot change (" + job.getReasonCode() + "); deliver a corrected file."
                : "Only failed or rejected folder deliveries can be retried (this job is " + job.getStatus().name().toLowerCase() + ").");
        }
        if (jobs.existsByRetryOfJobId(jobId) || jobs.existsByExtendsJobId(jobId)) {
            throw new ApiException(HttpStatus.CONFLICT, "JOB_SUPERSEDED",
                "A later job already retried or continued this file; see the newer job.");
        }

        ServerNode node = resolveNode(job, requestedNode);
        Path file = archivedFile(job);
        WatchFolderLayout layout = layoutOf(file).orElseThrow(() -> fileGone());
        String name = job.getFileName();
        try {
            FileInspector.Inspection inspection = FileInspector.inspect(file, WatchFilePolicy.isGzip(name),
                folders.maxFileBytes(), folders.maxGzipRatio(), registry.candidatePrefixLengths(node.getName()));
            if (!inspection.accepted()) {
                throw new ApiException(HttpStatus.CONFLICT, "JOB_NOT_RETRYABLE", "The archived file can no longer be ingested: " + inspection.detail());
            }
            IngestionJobRegistry.Claim claim = registry.claimWatcherFile(layout, name, node.getName(), node.getLogFormat(),
                inspection.checksum(), inspection.contentBytes(), job.getSourcePath(), inspection.prefixDigests(), jobId);
            IngestionJob next = claim.job();
            Path target = claim.isDuplicate()
                ? layout.archiveTarget(WatchFolderLayout.DUPLICATES, node.getName(), next.getId(), name)
                : Path.of(next.getSpoolPath());
            try {
                WatchFolderLayout.moveAtomically(file, target);
            } catch (IOException e) {
                if (claim.isDuplicate()) {
                    registry.archived(next.getId(), null);
                } else {
                    registry.abandonClaim(next.getId());
                }
                throw e;
            }
            registry.archived(jobId, null);
            if (claim.isDuplicate()) {
                registry.archived(next.getId(), target.toString());
            } else {
                registry.claimed(next.getId());
                dispatcher.wakeUp();
            }
            securityAudit.info("INGESTION_RETRY by={} job={} newJob={} server={} file={}", LogSanitizer.clean(username), jobId,
                next.getId(), node.getName(), LogSanitizer.clean(name));
            return jobs.findById(next.getId()).orElse(next);
        } catch (IOException e) {
            log.error("Retry of job {} failed: {}", jobId, e.getMessage());
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "RETRY_FAILED", "The archived file could not be taken again; see the server log.");
        }
    }

    private ServerNode resolveNode(IngestionJob job, String requested) {
        String wanted = requested == null || requested.isBlank() ? null : requested.trim();
        if (needsNodeChoice(job.getReasonCode())) {
            if (wanted == null) {
                throw ApiException.badRequest("Choose the node this file belongs to (parameter 'serverName').");
            }
            return nodes.findByName(wanted).orElseThrow(() -> ApiException.badRequest("Unknown server node: " + LogSanitizer.clean(wanted)));
        }
        if (wanted != null && !wanted.equalsIgnoreCase(job.getServerName())) {
            throw ApiException.badRequest("The node can only be chosen for files that could not be attributed to one.");
        }
        return nodes.findByName(job.getServerName()).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NODE_NOT_REGISTERED",
            "The node '" + job.getServerName() + "' is no longer registered."));
    }

    /** The job's archived file, only when it is a regular file inside a watch folder's failed/ or rejected/ folder. */
    private Path archivedFile(IngestionJob job) {
        if (job.getArchivePath() == null) {
            throw fileGone();
        }
        Path file = Path.of(job.getArchivePath()).toAbsolutePath().normalize();
        if (layoutOf(file).isEmpty() || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw fileGone();
        }
        return file;
    }

    private Optional<WatchFolderLayout> layoutOf(Path file) {
        return folders.layouts().stream()
            .filter(l -> file.startsWith(l.root().resolve(WatchFolderLayout.FAILED)) || file.startsWith(l.root().resolve(WatchFolderLayout.REJECTED)))
            .findFirst();
    }

    private static ApiException fileGone() {
        return new ApiException(HttpStatus.CONFLICT, "FILE_GONE", "The archived file is no longer available; deliver it again.");
    }
}
