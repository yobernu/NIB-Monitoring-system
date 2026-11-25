package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.service.ingestion.ChunkProgress;
import com.nibbank.monitor.service.ingestion.IngestionChunkWriter;
import com.nibbank.monitor.service.ingestion.PreparedLine;
import com.nibbank.monitor.service.parser.LogParserRegistry;
import com.nibbank.monitor.service.parser.NodeContext;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import org.springframework.dao.DataIntegrityViolationException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** NFR-2.1 chunked ingestion: batching, exactly-once resume, isolation of bad lines and concurrent writers. */
class IngestionPipelineTest extends AbstractIntegrationTest {

    @Autowired LogParserRegistry parsers;
    @Autowired IngestionChunkWriter writer;
    @Autowired ServerNodeRepository nodes;
    @Autowired IngestionJobRepository jobs;
    @Autowired TransactionTemplate tx;
    @Autowired Clock clock;
    @Autowired LogEntryRepository logEntries;
    @Autowired TransactionCorrelationService correlation;
    @Autowired RuleAlertPublisher publisher;

    private static String line(int i, String level, String txId) {
        return String.format("2026-10-01 10:00:%02d.000 | %s | nib-superapp-srv01 | TransferService | %s | +2519110000%02d | 7000000000%02d | 10.00 | step %d",
            i % 60, level, txId, i % 100, i % 100, i);
    }

    /** Same layout as {@link #line}, stamped now (arrival time): a live entry. */
    private String liveLine(int i, String level, String txId) {
        String ts = java.time.LocalDateTime.now(clock).minusSeconds(60 - i).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"));
        return ts + line(i, level, txId).substring(23);
    }

    private LogIngestionService pipeline(int chunkSize) {
        return new LogIngestionService(parsers, writer, nodes, clock, chunkSize);
    }

    /** Production semantics: a 15-minute live window (the test profile treats everything as live). */
    private LogIngestionService withLiveWindow(int chunkSize) {
        IngestionChunkWriter live = new IngestionChunkWriter(logEntries, correlation, publisher, nodes, jobs, clock, 15) {
            @Override
            public List<LogEntry> write(List<PreparedLine> lines, boolean isOnline, ChunkProgress progress) {
                return tx.execute(s -> super.write(lines, isOnline, progress)); // what @Transactional does on the bean
            }
        };
        return new LogIngestionService(parsers, live, nodes, clock, chunkSize);
    }

    private NodeContext node(String name) {
        return pipeline(1).nodeContext(name, "PIPE_DELIMITED");
    }

    private static InputStream bytes(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    /** A job record driven directly by the test (WATCHER source: no background worker picks it up). */
    private IngestionJob newJob() {
        IngestionJob job = new IngestionJob(IngestionJob.Source.WATCHER, "t.log", "nib-superapp-srv01", "PIPE_DELIMITED",
            true, "c".repeat(64), 1000, "test");
        job.setStatus(IngestionJob.Status.FAILED);
        return jobs.save(job);
    }

    @Test
    @DisplayName("Entries are written in chunks; progress (exact bytes), live alerts and node counters are committed with them")
    void chunkedWriteWithProgress() throws Exception {
        ServerNode before = nodes.findByName("nib-superapp-srv01").orElseThrow();
        long total0 = before.getTotalLogCount(), errors0 = before.getErrorLogCount();
        String content = String.join("\r\n",
            liveLine(1, "INFO", "TX-C-1"), liveLine(2, "ERROR", "TX-C-1"), "   at System.Data.SqlClient.Execute()",
            liveLine(3, "INFO", "TX-C-2"), "", liveLine(4, "CRITICAL", "TX-C-3"), liveLine(5, "ERROR", "TX-C-3"));
        IngestionJob job = newJob();

        LogIngestionService.Result r = withLiveWindow(2).ingest(bytes(content), node("nib-superapp-srv01"), true, job.getId(), 0, 0);

        assertEquals(7, r.linesRead());
        assertEquals(content.getBytes(StandardCharsets.UTF_8).length, r.processedBytes(), "CRLF bytes counted exactly");
        assertEquals(5, r.ingested());
        assertEquals(0, r.filtered());
        assertEquals(0, r.skipped());
        IngestionJob saved = jobs.findById(job.getId()).orElseThrow();
        assertEquals(7, saved.getLinesRead());
        assertEquals(5, saved.getIngestedCount());
        assertEquals(r.processedBytes(), saved.getProcessedBytes());
        assertEquals(0, saved.getHistoricalErrorCount());

        assertEquals(5, logRepo.count());
        assertEquals(3, traceRepo.count());
        LogEntry error = logRepo.findAll().stream().filter(e -> "step 2".equals(e.getMessage())).findFirst().orElseThrow();
        assertEquals("at System.Data.SqlClient.Execute()", error.getExceptionDetails(), "the stack frame stays with its entry");
        assertEquals(2, alertRepo.count(), "one alert per node, service and level while it is open (the 2nd ERROR is de-duplicated)");
        assertTrue(alertRepo.findAll().stream().allMatch(a -> a.getRuleKey().startsWith("LOG:nib-superapp-srv01:TransferService:")));
        ServerNode after = nodes.findByName("nib-superapp-srv01").orElseThrow();
        assertEquals(total0 + 5, after.getTotalLogCount());
        assertEquals(errors0 + 3, after.getErrorLogCount());
        assertEquals("DEGRADED", after.getStatus(), "a live CRITICAL entry degrades an ONLINE node");
        assertEquals("AUTO", after.getStatusSource());
        after.setStatus("ONLINE");
        after.setStatusSource("MANUAL");
        nodes.save(after);
    }

    @Test
    @DisplayName("Back-filled failures raise no per-entry alert and do not degrade the node; they are counted on the job")
    void backfillIsCountedNotAlerted() throws Exception {
        String content = String.join("\n", line(1, "ERROR", "TX-H-1"), line(2, "CRITICAL", "TX-H-2"), line(3, "INFO", "TX-H-3"));
        IngestionJob job = newJob();
        withLiveWindow(10).ingest(bytes(content), node("nib-superapp-srv01"), true, job.getId(), 0, 0);
        assertEquals(0, alertRepo.count());
        assertEquals(2, jobs.findById(job.getId()).orElseThrow().getHistoricalErrorCount());
        assertEquals("ONLINE", nodes.findByName("nib-superapp-srv01").orElseThrow().getStatus());
    }

    @Test
    @DisplayName("An operator's status is never overridden and a live success code at ERROR level is not a failure")
    void manualStatusAndSuccessCodes() throws Exception {
        ServerNode n = nodes.findByName("nib-superapp-srv01").orElseThrow();
        n.setStatus("OFFLINE");
        n.setStatusSource("MANUAL");
        nodes.save(n);
        try {
            String okAtError = java.time.LocalDateTime.now(clock).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSS"))
                + "|12|ERROR|Nib.Payments.P2P|P2P response\n{\"requestId\": \"FT26274ABC12\", \"resultCode\": \"ACSC\"}";
            withLiveWindow(5).ingest(bytes(okAtError + "\n" + liveLine(2, "CRITICAL", "TX-M-1")), node("nib-superapp-srv01"), true, null, 0, 0);
            assertEquals("OFFLINE", nodes.findByName("nib-superapp-srv01").orElseThrow().getStatus());
            assertEquals(1, alertRepo.count(), "only the CRITICAL entry alerts; the ACSC entry is a success");
        } finally {
            n = nodes.findByName("nib-superapp-srv01").orElseThrow();
            n.setStatus("ONLINE");
            nodes.save(n);
        }
    }

    @Test
    @DisplayName("Crash mid-file: committed chunks survive, the resume continues at the committed byte offset — exactly once")
    void crashAndResumeIsExactlyOnce() throws Exception {
        List<String> lines = IntStream.rangeClosed(1, 7).mapToObj(i -> line(i, "INFO", "TX-R-" + (i % 3))).toList();
        String content = String.join("\n", lines) + "\n";
        byte[] all = content.getBytes(StandardCharsets.UTF_8);
        IngestionJob job = newJob();

        // The disk fails after line 6: entries 1-2 and 3-4 are committed, entry 5 is still buffered and lost with the crash
        int failAt = String.join("\n", lines.subList(0, 6)).length() + 1;
        InputStream failing = new InputStream() {
            private int pos;
            @Override public int read() throws IOException {
                if (pos >= failAt) {
                    throw new IOException("disk error");
                }
                return all[pos++] & 0xFF;
            }
        };
        assertThrows(IOException.class, () -> pipeline(2).ingest(failing, node("nib-superapp-srv01"), true, job.getId(), 0, 0));
        IngestionJob crashed = jobs.findById(job.getId()).orElseThrow();
        assertEquals(4, crashed.getLinesRead(), "resume point = end of the last committed entry");
        assertEquals(String.join("\n", lines.subList(0, 4)).length() + 1, crashed.getProcessedBytes());
        assertEquals(4, logRepo.count());

        pipeline(2).ingest(bytes(content), node("nib-superapp-srv01"), true, job.getId(), crashed.getLinesRead(), crashed.getProcessedBytes());

        List<String> messages = logRepo.findAll().stream().map(LogEntry::getMessage).sorted().toList();
        assertEquals(IntStream.rangeClosed(1, 7).mapToObj(i -> "step " + i).sorted().toList(), messages);
        IngestionJob done = jobs.findById(job.getId()).orElseThrow();
        assertEquals(7, done.getLinesRead());
        assertEquals(all.length, done.getProcessedBytes());
        assertEquals(7, done.getIngestedCount());
    }

    @Test
    @DisplayName("NFR-3.3: an entry the database rejects is skipped; the rest of its chunk is stored")
    void badLineIsIsolated() throws Exception {
        IngestionChunkWriter refusing = new IngestionChunkWriter(logEntries, correlation, publisher, nodes, jobs, clock, 15) {
            @Override
            public List<LogEntry> write(List<PreparedLine> lines, boolean isOnline, ChunkProgress progress) {
                if (lines.stream().anyMatch(l -> "TX-BAD-1".equals(l.toEntity(isOnline).getTransactionId()))) {
                    throw new DataIntegrityViolationException("value rejected by the database");
                }
                return writer.write(lines, isOnline, progress);
            }
        };
        LogIngestionService pipeline = new LogIngestionService(parsers, refusing, nodes, clock, 10);
        String content = String.join("\n", line(1, "INFO", "TX-OK-1"), line(2, "INFO", "TX-BAD-1"), line(3, "INFO", "TX-OK-3"));
        IngestionJob job = newJob();

        LogIngestionService.Result r = pipeline.ingest(bytes(content), node("nib-superapp-srv01"), true, job.getId(), 0, 0);

        assertEquals(2, r.ingested());
        assertEquals(1, r.skipped());
        Set<String> stored = logRepo.findAll().stream().map(LogEntry::getTransactionId).collect(Collectors.toSet());
        assertEquals(Set.of("TX-OK-1", "TX-OK-3"), stored);
        IngestionJob saved = jobs.findById(job.getId()).orElseThrow();
        assertEquals(3, saved.getLinesRead());
        assertEquals(1, saved.getSkippedCount());
    }

    @Test
    @DisplayName("The file's node is authoritative: a server name written in the line does not re-attribute it")
    void nodeIsAuthoritative() throws Exception {
        pipeline(5).ingest(bytes(line(1, "INFO", "TX-ATTR-1").replace("nib-superapp-srv01", "nib-t24-core01")),
            node("nib-superapp-srv01"), true, null, 0, 0);
        assertEquals("nib-superapp-srv01", logRepo.findAll().get(0).getServerName());
    }

    @Test
    @DisplayName("Concurrent writers on the same transactions: one trace per transaction, every hop kept (no global lock)")
    void concurrentWritersShareTraces() throws Exception {
        int writers = 4;
        ExecutorService pool = Executors.newFixedThreadPool(writers);
        try {
            List<Callable<Long>> tasks = new ArrayList<>();
            for (int w = 0; w < writers; w++) {
                String server = List.of("nib-superapp-srv01", "nib-wso2-esb01", "nib-t24-core01", "nib-ethswitch-gw01").get(w);
                StringBuilder sb = new StringBuilder();
                for (int t = 0; t < 30; t++) {
                    sb.append(String.format("2026-10-01 10:%02d:%02d.000 | INFO | %s | Svc%d | TX-CC-%d | - | - | - | hop %d%n", t % 60, w, server, w, t, w));
                }
                String content = sb.toString();
                tasks.add(() -> pipeline(5).ingest(bytes(content), node(server), true, null, 0, 0).ingested());
            }
            long total = 0;
            for (Future<Long> f : pool.invokeAll(tasks)) {
                total += f.get();
            }
            assertEquals(120, total);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(30, traceRepo.count(), "duplicate traces for one transaction id");
        tx.executeWithoutResult(s -> {
            for (TransactionTrace t : traceRepo.findAll()) {
                assertEquals(4, t.getHops().size(), t.getTransactionId() + " lost hops");
            }
        });
    }

    @Test
    @DisplayName("Pooled keys: rows get unique ids from id_generators blocks (enables JDBC batching)")
    void pooledIdentifiers() throws Exception {
        long seedBefore = jdbc.queryForObject("SELECT next_val FROM id_generators WHERE gen_name = 'logs'", Long.class);
        String content = IntStream.rangeClosed(1, 20).mapToObj(i -> line(i, "INFO", "TX-ID-" + i)).collect(Collectors.joining("\n"));
        pipeline(7).ingest(bytes(content), node("nib-superapp-srv01"), true, null, 0, 0);
        List<Long> ids = logRepo.findAll().stream().map(LogEntry::getId).toList();
        assertEquals(20, new HashSet<>(ids).size());
        assertTrue(ids.stream().allMatch(id -> id > 0));
        long seedAfter = jdbc.queryForObject("SELECT next_val FROM id_generators WHERE gen_name = 'logs'", Long.class);
        assertTrue(seedAfter >= seedBefore, "generator row must never move backwards");
    }

    /** A realistic NLog-style fixture: CRLF, multi-line JSON and stack traces, framework noise, unreadable entries. */
    private static String messyFixture() {
        StringBuilder sb = new StringBuilder("cut-off tail of an earlier entry\r\n");
        for (int i = 0; i < 60; i++) {
            String ts = String.format("2026-10-01 10:%02d:%02d.%04d", i / 60, i % 60, i);
            switch (i % 6) {
                case 0 -> sb.append(ts).append("|1|INFO|Nib.Payments.P2P|P2P request ").append(i).append("\r\n")
                    .append("{\r\n  \"requestId\": \"FT26274A").append(String.format("%04d", i)).append("\",\r\n  \"amount\": \"1,250.00\"\r\n}\r\n");
                case 1 -> sb.append(ts).append("|2|ERROR|Nib.Payments.Gateway|Call failed ").append(i).append("\r\n")
                    .append("System.Net.Http.HttpRequestException: refused\r\n   at Nib.Gateway.Send()\r\n");
                case 2 -> sb.append(ts).append("|3|DEBUG|Microsoft.EntityFrameworkCore.Database.Command|Executed DbCommand (3ms)\r\n")
                    .append("SELECT \"t\".\"Id\" FROM \"Transfers\" AS \"t\"\r\n");
                case 3 -> sb.append("2026-13-01 10:00:00.0000|4|INFO|Nib.Api|bad month ").append(i).append("\r\n");
                case 4 -> sb.append(ts).append("|5|WARN|Nib.Api|slow ").append(i).append(" password = s3cret").append(i).append("\r\n");
                default -> sb.append(ts).append("|6|INFO|Nib.Api|plain ").append(i).append("\r\n\r\n");
            }
        }
        return sb.toString();
    }

    private List<String> storedRows() {
        return logRepo.findAll().stream()
            .map(e -> e.getTimestamp() + "|" + e.getLogLevel() + "|" + e.getMessage() + "|" + e.getExceptionDetails() + "|" + e.getTransactionId())
            .sorted().toList();
    }

    @Test
    @DisplayName("Property: a crash at any byte and a resume store exactly the rows of one clean pass; counters add up")
    void randomCrashPointsMatchACleanPass() throws Exception {
        String content = messyFixture();
        byte[] all = content.getBytes(StandardCharsets.UTF_8);

        IngestionJob clean = newJob();
        LogIngestionService.Result cleanRun = pipeline(4).ingest(bytes(content), node("nib-superapp-srv01"), true, clean.getId(), 0, 0);
        List<String> expected = storedRows();
        long lines = content.split("\r\n", -1).length - 1; // the fixture ends with CRLF
        assertEquals(lines, cleanRun.linesRead());
        assertEquals(all.length, cleanRun.processedBytes());
        IngestionJob cleanJob = jobs.findById(clean.getId()).orElseThrow();
        assertEquals(10, cleanJob.getRedactedCount(), "every 'password =' entry redacted");
        assertTrue(expected.stream().noneMatch(r -> r.contains("s3cret")), "no secret stored");
        // 60 entries + 1 orphan line: stored + filtered + skipped
        assertEquals(61, cleanJob.getIngestedCount() + cleanJob.getFilteredCount() + cleanJob.getSkippedCount());

        java.util.Random random = new java.util.Random(20261125L);
        for (int run = 0; run < 12; run++) {
            jdbc.update("DELETE FROM transaction_hops");
            jdbc.update("DELETE FROM transaction_traces");
            jdbc.update("DELETE FROM alerts");
            jdbc.update("DELETE FROM logs");
            IngestionJob job = newJob();
            int cut = 1 + random.nextInt(all.length - 1);
            InputStream failing = new InputStream() {
                private int pos;
                @Override public int read() throws IOException {
                    if (pos >= cut) {
                        throw new IOException("disk error at " + cut);
                    }
                    return all[pos++] & 0xFF;
                }
            };
            try {
                pipeline(4).ingest(failing, node("nib-superapp-srv01"), true, job.getId(), 0, 0);
            } catch (IOException expectedCrash) {
                // the crash
            }
            IngestionJob crashed = jobs.findById(job.getId()).orElseThrow();
            assertTrue(crashed.getProcessedBytes() <= cut, "never commits past what was read");
            pipeline(4).ingest(bytes(content), node("nib-superapp-srv01"), true, job.getId(), crashed.getLinesRead(), crashed.getProcessedBytes());
            assertEquals(expected, storedRows(), "crash at byte " + cut);
            IngestionJob done = jobs.findById(job.getId()).orElseThrow();
            assertEquals(all.length, done.getProcessedBytes(), "crash at byte " + cut);
            assertEquals(lines, done.getLinesRead(), "crash at byte " + cut);
            assertEquals(List.of(cleanJob.getIngestedCount(), cleanJob.getFilteredCount(), cleanJob.getSkippedCount(), cleanJob.getRedactedCount()),
                List.of(done.getIngestedCount(), done.getFilteredCount(), done.getSkippedCount(), done.getRedactedCount()),
                "counters after a crash at byte " + cut + " equal one clean pass");
        }
    }
}
