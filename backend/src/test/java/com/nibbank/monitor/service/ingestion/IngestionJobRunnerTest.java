package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.IngestionJob.Status;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.LogIngestionService;
import com.nibbank.monitor.service.RuleAlertPublisher;
import com.nibbank.monitor.service.parser.LogParserRegistry;
import com.nibbank.monitor.service.parser.NodeContext;
import com.nibbank.monitor.service.watcher.WatchFolderLayout;
import com.nibbank.monitor.service.watcher.WatchFolders;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Transient database errors are retried with back-off; persistent ones fail the job, alert and keep the file. */
class IngestionJobRunnerTest extends AbstractIntegrationTest {

    @TempDir Path root;

    @Autowired IngestionJobRepository jobRepo;
    @Autowired IngestionJobRegistry registry;
    @Autowired LogParserRegistry parsers;
    @Autowired IngestionChunkWriter writer;
    @Autowired ServerNodeRepository nodes;
    @Autowired RuleAlertPublisher publisher;
    @Autowired Clock clock;

    private IngestionJobRunner runnerWithDatabaseDown() {
        LogIngestionService down = new LogIngestionService(parsers, writer, nodes, clock, 10) {
            @Override
            public Result ingest(InputStream in, NodeContext node, boolean online, Long jobId, long lines, long bytes) {
                throw new DataAccessResourceFailureException("connection refused");
            }
        };
        return new IngestionJobRunner(jobRepo, down, publisher, new WatchFolders(List.of(root.toString()), 1L << 30, 200), clock);
    }

    /** A claimed watcher file whose job waits for a retry far in the future (the dispatcher leaves it alone). */
    private IngestionJob parkedJob() throws Exception {
        WatchFolderLayout layout = new WatchFolderLayout(root);
        layout.prepare();
        IngestionJobRegistry.Claim claim = registry.claimWatcherFile(layout, "a.log", "nib-superapp-srv01", "PIPE_DELIMITED",
            "c".repeat(64), 10, "nib-superapp-srv01/a.log", java.util.Map.of());
        Path spool = Path.of(claim.job().getSpoolPath());
        Files.createDirectories(spool.getParent());
        Files.writeString(spool, "2026-10-01 10:00:00 | INFO | n | S | x\n");
        IngestionJob job = jobRepo.findById(claim.job().getId()).orElseThrow();
        job.setStatus(Status.RETRYING);
        job.setNextRetryAt(LocalDateTime.now(clock).plusDays(1));
        return jobRepo.save(job);
    }

    @Test
    @DisplayName("Back-off doubles from 30 s and is capped at 30 minutes")
    void backoff() {
        assertEquals(Duration.ofSeconds(30), IngestionJobRunner.backoff(1));
        assertEquals(Duration.ofMinutes(1), IngestionJobRunner.backoff(2));
        assertEquals(Duration.ofMinutes(16), IngestionJobRunner.backoff(6));
        assertEquals(Duration.ofMinutes(30), IngestionJobRunner.backoff(7));
    }

    @Test
    @DisplayName("Database unavailable: RETRYING with a resume time, then FAILED after the last attempt with an alert; the file is kept")
    void retriesThenFails() throws Exception {
        IngestionJobRunner runner = runnerWithDatabaseDown();
        IngestionJob job = parkedJob();

        IngestionJob afterFirst = runner.run(job.getId());
        assertEquals(Status.RETRYING, afterFirst.getStatus());
        assertEquals(1, afterFirst.getAttempts());
        assertEquals("DATABASE_UNAVAILABLE", afterFirst.getReasonCode());
        assertTrue(afterFirst.getNextRetryAt().isAfter(LocalDateTime.now(clock).plusSeconds(20)));

        IngestionJob last = afterFirst;
        for (int i = 2; i <= IngestionJobRunner.MAX_ATTEMPTS; i++) {
            last = runner.run(job.getId());
        }
        assertEquals(Status.FAILED, last.getStatus());
        assertEquals(IngestionJobRunner.MAX_ATTEMPTS, last.getAttempts());
        assertTrue(alertRepo.findAll().stream().anyMatch(a -> "INGESTION_FAILED:nib-superapp-srv01".equals(a.getRuleKey())));
        assertTrue(Files.exists(root.resolve("failed/nib-superapp-srv01/" + job.getId() + "_a.log")), "kept in failed/ for a retry");
    }

    @Test
    @DisplayName("A job whose file vanished fails with SOURCE_MISSING instead of blocking its node")
    void missingSource() throws Exception {
        IngestionJob job = parkedJob();
        Files.delete(Path.of(job.getSpoolPath()));
        IngestionJob result = runnerWithDatabaseDown().run(job.getId());
        assertEquals(Status.FAILED, result.getStatus());
        assertEquals("SOURCE_MISSING", result.getReasonCode());
    }
}
