package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.ingestion.IngestionJobService;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** FR-1.1 directory watcher: claim, ingest, archive, de-duplicate and resume after a crash. */
class ScheduledLogWatcherTest extends AbstractIntegrationTest {

    private static final String WSO2_1 = "[2026-10-01 10:00:00.000] [INFO] [nib-wso2-esb01] [Med] <TransactionId>TX-W-1</TransactionId><Message>routed</Message>";
    private static final String WSO2_2 = "[2026-10-01 10:00:01.000] [ERROR] [nib-wso2-esb01] [Med] <TransactionId>TX-W-2</TransactionId><Message>timeout</Message>";
    private static final String WSO2_3 = "[2026-10-01 10:00:02.000] [INFO] [nib-wso2-esb01] [Med] <TransactionId>TX-W-3</TransactionId><Message>routed</Message>";

    @TempDir Path incoming;

    @Autowired IngestionJobService jobService;
    @Autowired IngestionJobRepository jobRepo;
    @Autowired ServerNodeRepository nodes;

    private ScheduledLogWatcher watcher(long minAgeMs) {
        return new ScheduledLogWatcher(jobService, nodes, List.of(incoming.toString()), minAgeMs);
    }

    private Path oldFile(Path p, String content) throws Exception {
        Files.createDirectories(p.getParent());
        Files.writeString(p, content, StandardCharsets.UTF_8);
        assertTrue(p.toFile().setLastModified(System.currentTimeMillis() - 60_000));
        return p;
    }

    private List<String> names(String folder) {
        File[] files = incoming.resolve(folder).toFile().listFiles();
        return files == null ? List.of() : java.util.Arrays.stream(files).map(File::getName).toList();
    }

    private Set<String> storedTxIds() {
        return logRepo.findAll().stream().map(LogEntry::getTransactionId).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("Server sub-folder file is ingested with the node's format and archived to processed/")
    void ingestsServerFolderFileAndArchivesIt() throws Exception {
        Path f = oldFile(incoming.resolve("nib-wso2-esb01/wso2carbon.log"), WSO2_1 + "\n" + WSO2_2 + "\n");
        watcher(2000).scanDirectory(incoming.toFile());

        assertFalse(Files.exists(f), "source file must be moved");
        assertEquals(Set.of("TX-W-1", "TX-W-2"), storedTxIds());
        assertTrue(logRepo.findAll().stream().allMatch(l -> "nib-wso2-esb01".equals(l.getServerName())));
        List<String> archived = names("processed");
        assertEquals(1, archived.size());
        assertTrue(archived.get(0).endsWith("_wso2carbon.log"), archived.get(0));
        assertTrue(names("processing").isEmpty());

        IngestionJob job = jobRepo.findAll().get(0);
        assertEquals(IngestionJob.Source.WATCHER, job.getSource());
        assertEquals(IngestionJob.Status.COMPLETED, job.getStatus());
        assertEquals(2, job.getIngestedCount());
        assertEquals(64, job.getChecksumSha256().length());
    }

    @Test
    void flatFileServerIsDetectedFromName() throws Exception {
        oldFile(incoming.resolve("t24_eod.log"), "2026-10-01 10:00:00 [INFO] nib-t24-core01 T24Posting: TX-T24-1 posted\n");
        watcher(2000).scanDirectory(incoming.toFile());
        assertEquals(1, logRepo.count());
        assertEquals("nib-t24-core01", logRepo.findAll().get(0).getServerName());
    }

    @Test
    void fileStillBeingWrittenIsSkipped() throws Exception {
        Path f = incoming.resolve("superapp_live.log");
        Files.writeString(f, "partial line");
        watcher(60_000).scanDirectory(incoming.toFile());
        assertTrue(Files.exists(f), "file must stay in place until it is stable");
        assertEquals(0, jobRepo.count());
        assertEquals(0, logRepo.count());
    }

    @Test
    void unregisteredServerFolderIsIgnored() throws Exception {
        Path f = oldFile(incoming.resolve("rogue-node/evil.log"), WSO2_1 + "\n");
        watcher(2000).scanDirectory(incoming.toFile());
        assertTrue(Files.exists(f));
        assertEquals(0, logRepo.count());
    }

    @Test
    void nonLogAndEmptyFilesAreIgnored() throws Exception {
        oldFile(incoming.resolve("readme.md"), "not a log");
        oldFile(incoming.resolve("empty.log"), "");
        watcher(2000).scanDirectory(incoming.toFile());
        assertEquals(0, jobRepo.count());
        assertTrue(Files.exists(incoming.resolve("readme.md")));
    }

    @Test
    @DisplayName("A file dropped again (same checksum) is archived as DUPLICATE_ and not re-ingested")
    void duplicateIsNotReingested() throws Exception {
        oldFile(incoming.resolve("nib-wso2-esb01/a.log"), WSO2_1 + "\n" + WSO2_2 + "\n");
        watcher(2000).scanDirectory(incoming.toFile());
        oldFile(incoming.resolve("nib-wso2-esb01/copy-of-a.log"), WSO2_1 + "\n" + WSO2_2 + "\n");
        watcher(2000).scanDirectory(incoming.toFile());

        assertEquals(2, logRepo.count(), "lines stored twice");
        assertEquals(1, jobRepo.count());
        assertTrue(names("processed").stream().anyMatch(n -> n.startsWith("DUPLICATE_") && n.endsWith("copy-of-a.log")), names("processed").toString());
    }

    @Test
    @DisplayName("Crash recovery: a claimed file resumes after the last committed line — no loss, no duplicates")
    void resumesInterruptedJobExactlyOnce() throws Exception {
        // State left by a crash: the file was claimed, line 1 was committed together with the job's resume point
        Path processing = Files.createDirectories(incoming.resolve("processing"));
        String content = WSO2_1 + "\n" + WSO2_2 + "\n" + WSO2_3 + "\n";
        Path claimed = processing.resolve("20261001_100000_000_wso2carbon.log");
        Files.writeString(claimed, content, StandardCharsets.UTF_8);
        IngestionJob job = jobService.createWatcherJob("wso2carbon.log", "nib-wso2-esb01", "XML_BRACKETED",
            IngestionJobService.sha256(claimed), Files.size(claimed), claimed);
        ingest(WSO2_1, "XML_BRACKETED", "nib-wso2-esb01", true);
        job.setStatus(IngestionJob.Status.RUNNING);
        job.setLinesRead(1);
        job.setProcessedBytes(WSO2_1.getBytes(StandardCharsets.UTF_8).length + 1);
        job.setIngestedCount(1);
        jobRepo.save(job);

        watcher(2000).scanDirectory(incoming.toFile());

        assertEquals(3, logRepo.count(), "expected exactly the three lines once");
        assertEquals(Set.of("TX-W-1", "TX-W-2", "TX-W-3"), storedTxIds());
        IngestionJob done = jobRepo.findById(job.getId()).orElseThrow();
        assertEquals(IngestionJob.Status.COMPLETED, done.getStatus());
        assertEquals(3, done.getLinesRead());
        assertEquals(3, done.getIngestedCount());
        assertFalse(Files.exists(claimed));
        assertTrue(names("processed").contains("20261001_100000_000_wso2carbon.log"));
    }

    @Test
    @DisplayName("A claimed file that has disappeared fails its job instead of blocking the watcher")
    void missingClaimedFileFailsJob() throws Exception {
        Path processing = Files.createDirectories(incoming.resolve("processing"));
        Path claimed = processing.resolve("gone.log");
        Files.writeString(claimed, WSO2_1);
        IngestionJob job = jobService.createWatcherJob("gone.log", "nib-wso2-esb01", "XML_BRACKETED",
            IngestionJobService.sha256(claimed), Files.size(claimed), claimed);
        job.setStatus(IngestionJob.Status.RUNNING);
        jobRepo.save(job);
        Files.delete(claimed);

        watcher(2000).scanDirectory(incoming.toFile());
        IngestionJob failed = jobRepo.findById(job.getId()).orElseThrow();
        assertEquals(IngestionJob.Status.FAILED, failed.getStatus());
        assertNotNull(failed.getErrorMessage());
    }
}
