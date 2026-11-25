package com.nibbank.monitor.service.watcher;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.IngestionJob.Status;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.RuleAlertPublisher;
import com.nibbank.monitor.service.ingestion.IngestionDispatcher;
import com.nibbank.monitor.service.ingestion.IngestionJobRegistry;
import com.nibbank.monitor.service.ingestion.IngestionJobRunner;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** FR-1.1 folder ingestion end to end: routing, stability, safety checks, duplicates, archives and crash recovery. */
class FolderIngestionTest extends AbstractIntegrationTest {

    private static final String WSO2_1 = "[2026-10-01 10:00:00.000] [INFO] [nib-wso2-esb01] [Med] <TransactionId>TX-W-1</TransactionId><Message>routed</Message>";
    private static final String WSO2_2 = "[2026-10-01 10:00:01.000] [ERROR] [nib-wso2-esb01] [Med] <TransactionId>TX-W-2</TransactionId><Message>timeout</Message>";
    private static final String WSO2 = WSO2_1 + "\n" + WSO2_2 + "\n";
    private static final String PIPE = "2026-10-01 10:00:01.000 | INFO | nib-superapp-srv01 | TransferService | TX-F-1 | - | - | 10.00 | ok\n";

    @TempDir Path root;

    @Autowired ServerNodeRepository nodes;
    @Autowired IngestionJobRepository jobRepo;
    @Autowired IngestionJobRegistry registry;
    @Autowired IngestionJobRunner runner;
    @Autowired IngestionDispatcher dispatcher;
    @Autowired RuleAlertPublisher publisher;
    @Autowired Clock clock;

    private WatchFolderLayout layout;

    @BeforeEach
    void layout() {
        layout = new WatchFolderLayout(root);
    }

    private ScheduledLogWatcher watcher(int stableScans) {
        WatchFolders folders = new WatchFolders(List.of(root.toString()), 50L << 20, 200);
        return new ScheduledLogWatcher(folders, nodes, jobRepo, registry, runner, dispatcher, publisher, clock,
            stableScans, 0, 4, "rwxrwx---");
    }

    private Path write(String relative, String content) throws Exception {
        Path p = root.resolve(relative);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content, StandardCharsets.UTF_8);
        return p;
    }

    private IngestionJob only(Status... expected) {
        List<IngestionJob> all = jobRepo.findAll();
        assertEquals(1, all.size(), () -> "jobs: " + all.stream().map(j -> j.getFileName() + "=" + j.getStatus()).toList());
        IngestionJob job = all.get(0);
        assertTrue(Set.of(expected).contains(job.getStatus()), () -> job.getStatus() + " " + job.getReasonCode() + " " + job.getErrorMessage());
        return job;
    }

    private IngestionJob awaitFinal(long jobId) {
        IngestionJob[] last = new IngestionJob[1];
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(50)).until(() -> {
            last[0] = jobRepo.findById(jobId).orElseThrow();
            return last[0].getStatus().isTerminal();
        });
        return last[0];
    }

    private List<String> files(String folder) throws Exception {
        Path dir = root.resolve(folder);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(Files::isRegularFile).map(p -> dir.relativize(p).toString().replace('\\', '/')).sorted().toList();
        }
    }

    private Set<String> storedTxIds() {
        return logRepo.findAll().stream().map(LogEntry::getTransactionId).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("A file in a node folder is claimed, ingested by the dispatcher and archived to processed/<node>/<job>_<name>")
    void nodeFolderFile() throws Exception {
        write("nib-wso2-esb01/2026/11/wso2carbon.log", WSO2);
        watcher(1).scan(layout);

        IngestionJob job = awaitFinal(only(Status.QUEUED, Status.RUNNING, Status.COMPLETED).getId());
        assertEquals(Status.COMPLETED, job.getStatus());
        assertEquals("nib-wso2-esb01", job.getServerName());
        assertEquals("nib-wso2-esb01/2026/11/wso2carbon.log", job.getSourcePath(), "relative path, never absolute");
        assertEquals(WSO2.getBytes(StandardCharsets.UTF_8).length, job.getProcessedBytes());
        assertEquals(Set.of("TX-W-1", "TX-W-2"), storedTxIds());
        assertEquals(List.of("nib-wso2-esb01/" + job.getId() + "_wso2carbon.log"), files("processed"));
        assertTrue(job.getArchivePath().endsWith(job.getId() + "_wso2carbon.log"));
        assertEquals(List.of(), files("processing"));
        assertFalse(Files.exists(root.resolve("nib-wso2-esb01/2026/11/wso2carbon.log")));
    }

    @Test
    @DisplayName("Flat files are routed by node file-name patterns; a file no node claims is REJECTED, never defaulted")
    void flatFilesAndUnknownNodes() throws Exception {
        write("wso2carbon.log.2026-11-24", WSO2);
        write("gateway.log", PIPE);
        write("nib-new-node/a.log", PIPE);
        watcher(1).scan(layout);

        List<IngestionJob> jobs = jobRepo.findAll();
        assertEquals(3, jobs.size());
        IngestionJob routed = jobs.stream().filter(j -> j.getFileName().startsWith("wso2carbon")).findFirst().orElseThrow();
        assertEquals("nib-wso2-esb01", routed.getServerName());
        assertEquals(Status.COMPLETED, awaitFinal(routed.getId()).getStatus());

        List<IngestionJob> rejected = jobs.stream().filter(j -> j.getStatus() == Status.REJECTED).toList();
        assertEquals(2, rejected.size());
        assertTrue(rejected.stream().allMatch(j -> "UNKNOWN_NODE".equals(j.getReasonCode()) && j.getServerName() == null));
        assertEquals(2, files("rejected/_unrouted").size());
        assertTrue(alertRepo.findAll().stream().anyMatch(a -> "INGESTION_REJECTED:_unrouted".equals(a.getRuleKey())));
    }

    @Test
    @DisplayName("A file is taken only after it stopped changing; files being copied (*.part, dot files) are left alone")
    void stabilityAndTemporaryNames() throws Exception {
        ScheduledLogWatcher w = watcher(2);
        Path growing = write("nib-wso2-esb01/live.log", WSO2_1 + "\n");
        write("nib-wso2-esb01/upload.log.part", WSO2);
        write("nib-wso2-esb01/.hidden.log", WSO2);
        w.scan(layout);
        assertEquals(0, jobRepo.count(), "first sighting");
        Files.writeString(growing, WSO2, StandardCharsets.UTF_8);
        w.scan(layout);
        assertEquals(0, jobRepo.count(), "it changed since the last scan");
        w.scan(layout);
        IngestionJob job = awaitFinal(only(Status.QUEUED, Status.RUNNING, Status.COMPLETED).getId());
        assertEquals(Status.COMPLETED, job.getStatus());
        assertEquals(Set.of("TX-W-1", "TX-W-2"), storedTxIds(), "the complete file, not the first half");
        assertTrue(Files.exists(root.resolve("nib-wso2-esb01/upload.log.part")));
        assertTrue(Files.exists(root.resolve("nib-wso2-esb01/.hidden.log")));
    }

    @Test
    @DisplayName("The same content again (renamed, or gzip-compressed) becomes a DUPLICATE job in duplicates/ — ingested once")
    void duplicatesIncludingGzip() throws Exception {
        ScheduledLogWatcher w = watcher(1);
        write("nib-wso2-esb01/a.log", WSO2);
        w.scan(layout);
        IngestionJob first = awaitFinal(only(Status.QUEUED, Status.RUNNING, Status.COMPLETED).getId());

        write("nib-wso2-esb01/renamed.log", WSO2);
        Path gz = root.resolve("nib-wso2-esb01/a.log.gz");
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(gz))) {
            out.write(WSO2.getBytes(StandardCharsets.UTF_8));
        }
        w.scan(layout);

        List<IngestionJob> dups = jobRepo.findAll().stream().filter(j -> j.getStatus() == Status.DUPLICATE).toList();
        assertEquals(2, dups.size());
        assertTrue(dups.stream().allMatch(j -> first.getId().equals(j.getDuplicateOfJobId())));
        assertEquals(2, files("duplicates/nib-wso2-esb01").size());
        assertEquals(2, logRepo.count(), "nothing stored twice");
    }

    @Test
    @DisplayName("Compressed logs are ingested; decompression bombs are refused (GZIP_LIMIT)")
    void gzipFiles() throws Exception {
        Path gz = root.resolve("nib-superapp-srv01/app.log.1.gz");
        Files.createDirectories(gz.getParent());
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(gz))) {
            out.write(PIPE.getBytes(StandardCharsets.UTF_8));
        }
        Path bomb = root.resolve("nib-superapp-srv01/bomb.log.gz");
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(bomb))) {
            byte[] block = "a".repeat(1 << 20).getBytes(StandardCharsets.US_ASCII);
            for (int i = 0; i < 40; i++) {
                out.write(block);
            }
        }
        watcher(1).scan(layout);

        IngestionJob refused = jobRepo.findAll().stream().filter(j -> j.getFileName().equals("bomb.log.gz")).findFirst().orElseThrow();
        assertEquals(Status.REJECTED, refused.getStatus());
        assertEquals("GZIP_LIMIT", refused.getReasonCode());
        IngestionJob ok = jobRepo.findAll().stream().filter(j -> j.getFileName().equals("app.log.1.gz")).findFirst().orElseThrow();
        assertEquals(Status.COMPLETED, awaitFinal(ok.getId()).getStatus());
        assertEquals(Set.of("TX-F-1"), storedTxIds());
    }

    @Test
    @DisplayName("Unsafe or unusable files are refused with a reason and moved to rejected/<node>/")
    void unsafeFilesAreRejected() throws Exception {
        Path secret = Files.writeString(Files.createTempFile(root.getParent(), "outside", ".log"), PIPE);
        try {
            Path node = Files.createDirectories(root.resolve("nib-superapp-srv01"));
            Files.createSymbolicLink(node.resolve("link.log"), secret);
            Files.createLink(node.resolve("hard.log"), secret);
            Files.write(node.resolve("binary.log"), new byte[] {'a', 0, 'b', '\n'});
            Files.write(node.resolve("empty.log"), new byte[0]);
            write("nib-superapp-srv01/logs.zip", "PK");
            write("nib-superapp-srv01/report.xlsx", "x");
            watcher(1).scan(layout);

            var reasons = jobRepo.findAll().stream().collect(Collectors.toMap(IngestionJob::getFileName, IngestionJob::getReasonCode));
            assertEquals("LINK_NOT_ALLOWED", reasons.get("link.log"));
            assertEquals("HARD_LINK_NOT_ALLOWED", reasons.get("hard.log"));
            assertEquals("BINARY_FILE", reasons.get("binary.log"));
            assertEquals("EMPTY_FILE", reasons.get("empty.log"));
            assertEquals("ARCHIVE_NOT_SUPPORTED", reasons.get("logs.zip"));
            assertEquals("UNSUPPORTED_FILE_TYPE", reasons.get("report.xlsx"));
            assertTrue(jobRepo.findAll().stream().allMatch(j -> j.getStatus() == Status.REJECTED));
            try (Stream<Path> moved = Files.list(root.resolve("rejected/nib-superapp-srv01"))) {
                assertEquals(6, moved.count(), "every refused file is moved out of the drop folder");
            }
            assertEquals(0, logRepo.count(), "the linked file outside the drop folder was never read");
            assertEquals(PIPE, Files.readString(secret), "the link target is untouched");
        } finally {
            Files.deleteIfExists(secret);
        }
    }

    @Test
    @DisplayName("A file in another format than its node's is REJECTED (FORMAT_MISMATCH) before anything is stored")
    void formatMismatch() throws Exception {
        write("nib-t24-core01/core.log", WSO2);
        watcher(1).scan(layout);
        IngestionJob job = awaitFinal(only(Status.QUEUED, Status.RUNNING, Status.REJECTED).getId());
        assertEquals(Status.REJECTED, job.getStatus());
        assertEquals("FORMAT_MISMATCH", job.getReasonCode());
        assertEquals(0, logRepo.count());
        assertEquals(List.of("nib-t24-core01/" + job.getId() + "_core.log"), files("rejected"));
        assertTrue(alertRepo.findAll().stream().anyMatch(a -> "INGESTION_REJECTED:nib-t24-core01".equals(a.getRuleKey())));
    }

    @Test
    @DisplayName("Crash recovery: an interrupted claim is completed, a lost one undone, and an orphan in processing/ is taken again")
    void crashRecovery() throws Exception {
        layout.prepare();
        // 1. claim registered and file moved, but the job never left CLAIMING
        IngestionJobRegistry.Claim moved = registry.claimWatcherFile(layout, "moved.log", "nib-wso2-esb01", "XML_BRACKETED",
            "a".repeat(64), WSO2.length(), "nib-wso2-esb01/moved.log");
        Path movedPath = Path.of(moved.job().getSpoolPath());
        Files.createDirectories(movedPath.getParent());
        Files.writeString(movedPath, WSO2);
        // 2. claim registered, crash before the move: the file is still in the drop folder
        IngestionJobRegistry.Claim notMoved = registry.claimWatcherFile(layout, "later.log", "nib-superapp-srv01", "PIPE_DELIMITED",
            "b".repeat(64), PIPE.length(), "nib-superapp-srv01/later.log");
        // 3. a file in processing/ that no job owns
        write("processing/nib-superapp-srv01/77_orphan.log",
            "2026-10-01 10:00:09.000 | INFO | nib-superapp-srv01 | TransferService | TX-ORPHAN | - | - | 1.00 | found\n");

        watcher(1).recover(layout);

        assertEquals(Status.COMPLETED, awaitFinal(moved.job().getId()).getStatus());
        assertTrue(jobRepo.findById(notMoved.job().getId()).isEmpty(), "an unmoved claim is forgotten; the next scan claims the file");
        IngestionJob orphan = jobRepo.findAll().stream().filter(j -> "orphan.log".equals(j.getFileName())).findFirst().orElseThrow();
        assertEquals(Status.COMPLETED, awaitFinal(orphan.getId()).getStatus());
        assertEquals(Set.of("TX-W-1", "TX-W-2", "TX-ORPHAN"), storedTxIds());
        assertEquals(List.of(), files("processing"));
    }

    @Test
    @DisplayName("A newly registered node gets its drop folder, writable by the delivery group")
    void nodeFolderCreated() throws Exception {
        watcher(1).onNodeRegistered(new NodeRegisteredEvent("nib-new-node01"));
        Path dir = root.resolve("nib-new-node01");
        assertTrue(Files.isDirectory(dir));
        assertEquals("rwxrwx---", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir)));
    }
}
