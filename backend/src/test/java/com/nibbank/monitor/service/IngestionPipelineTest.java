package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.ingestion.IngestionChunkWriter;
import com.nibbank.monitor.service.parser.LogParserRegistry;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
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

    private static String line(int i, String level, String txId) {
        return String.format("2026-10-01 10:00:%02d.000 | %s | nib-superapp-srv01 | TransferService | %s | +2519110000%02d | 7000000000%02d | 10.00 | step %d",
            i % 60, level, txId, i % 100, i % 100, i);
    }

    private LogIngestionService pipeline(int chunkSize) {
        return new LogIngestionService(parsers, writer, nodes, chunkSize);
    }

    /** A job record driven directly by the test (WATCHER source: no background worker picks it up). */
    private IngestionJob newJob() {
        IngestionJob job = new IngestionJob(IngestionJob.Source.WATCHER, "t.log", "nib-superapp-srv01", "PIPE_DELIMITED",
            true, "c".repeat(64), 1000, "test");
        job.setStatus(IngestionJob.Status.FAILED);
        return jobs.save(job);
    }

    @Test
    @DisplayName("Lines are written in chunks; job progress, alerts and node counters are committed with them")
    void chunkedWriteWithProgress() throws Exception {
        ServerNode before = nodes.findByName("nib-superapp-srv01").orElseThrow();
        long total0 = before.getTotalLogCount(), errors0 = before.getErrorLogCount();
        String content = String.join("\n",
            line(1, "INFO", "TX-C-1"), line(2, "ERROR", "TX-C-1"), "   at System.Data.SqlClient.Execute()",
            line(3, "INFO", "TX-C-2"), "", line(4, "CRITICAL", "TX-C-3"), line(5, "INFO", "TX-C-3"));
        IngestionJob job = newJob();

        LogIngestionService.Result r = pipeline(2).ingest(new BufferedReader(new StringReader(content)),
            "PIPE_DELIMITED", "nib-superapp-srv01", true, job.getId(), 0, 0);

        assertEquals(7, r.linesRead());
        assertEquals(5, r.ingested());
        assertEquals(1, r.filtered());
        assertEquals(0, r.skipped());
        IngestionJob saved = jobs.findById(job.getId()).orElseThrow();
        assertEquals(7, saved.getLinesRead());
        assertEquals(5, saved.getIngestedCount());
        assertEquals(1, saved.getFilteredCount());
        assertEquals(r.processedBytes(), saved.getProcessedBytes());

        assertEquals(5, logRepo.count());
        assertEquals(3, traceRepo.count());
        assertEquals(2, alertRepo.count(), "one alert per ERROR/CRITICAL line");
        ServerNode after = nodes.findByName("nib-superapp-srv01").orElseThrow();
        assertEquals(total0 + 5, after.getTotalLogCount());
        assertEquals(errors0 + 2, after.getErrorLogCount());
        assertEquals("DEGRADED", after.getStatus(), "a CRITICAL line degrades the node");
        after.setStatus("ONLINE");
        nodes.save(after);
    }

    @Test
    @DisplayName("Crash mid-file: committed chunks survive, the resume continues after them — every line stored exactly once")
    void crashAndResumeIsExactlyOnce() throws Exception {
        List<String> lines = IntStream.rangeClosed(1, 7).mapToObj(i -> line(i, "INFO", "TX-R-" + (i % 3))).toList();
        String content = String.join("\n", lines) + "\n";
        IngestionJob job = newJob();

        // The source dies while reading line 6: chunks [1,2] [3,4] are committed, line 5 is lost with the crash
        Reader failing = new Reader() {
            private final StringReader inner = new StringReader(String.join("\n", lines.subList(0, 5)) + "\n");
            private boolean exhausted;
            @Override public int read(char[] buf, int off, int len) throws IOException {
                int n = inner.read(buf, off, len);
                if (n < 0) {
                    if (exhausted) throw new IOException("disk error");
                    exhausted = true;
                    throw new IOException("disk error");
                }
                return n;
            }
            @Override public void close() { }
        };
        assertThrows(IOException.class, () -> pipeline(2).ingest(new BufferedReader(failing, 16), "PIPE_DELIMITED",
            "nib-superapp-srv01", true, job.getId(), 0, 0));
        IngestionJob crashed = jobs.findById(job.getId()).orElseThrow();
        assertEquals(4, crashed.getLinesRead(), "resume point = last committed chunk");
        assertEquals(4, logRepo.count());

        pipeline(2).ingest(new BufferedReader(new StringReader(content)), "PIPE_DELIMITED", "nib-superapp-srv01", true,
            job.getId(), crashed.getLinesRead(), crashed.getProcessedBytes());

        List<String> messages = logRepo.findAll().stream().map(LogEntry::getMessage).sorted().toList();
        assertEquals(IntStream.rangeClosed(1, 7).mapToObj(i -> "step " + i).sorted().toList(), messages);
        IngestionJob done = jobs.findById(job.getId()).orElseThrow();
        assertEquals(7, done.getLinesRead());
        assertEquals(7, done.getIngestedCount());
    }

    @Test
    @DisplayName("NFR-3.3: a line the database rejects is skipped; the rest of its chunk is stored")
    void badLineIsIsolated() throws Exception {
        String overflowing = "2026-10-01 10:00:09.000 | INFO | nib-superapp-srv01 | TransferService | TX-BAD-1 | +251911000009 | 700000000009 | 99999999999999999999.99 | amount overflow";
        String content = String.join("\n", line(1, "INFO", "TX-OK-1"), overflowing, line(3, "INFO", "TX-OK-3"));
        IngestionJob job = newJob();

        LogIngestionService.Result r = pipeline(10).ingest(new BufferedReader(new StringReader(content)),
            "PIPE_DELIMITED", "nib-superapp-srv01", true, job.getId(), 0, 0);

        assertEquals(2, r.ingested());
        assertEquals(1, r.skipped());
        Set<String> stored = logRepo.findAll().stream().map(LogEntry::getTransactionId).collect(Collectors.toSet());
        assertEquals(Set.of("TX-OK-1", "TX-OK-3"), stored);
        IngestionJob saved = jobs.findById(job.getId()).orElseThrow();
        assertEquals(3, saved.getLinesRead());
        assertEquals(1, saved.getSkippedCount());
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
                tasks.add(() -> pipeline(5).ingest(new BufferedReader(new StringReader(content)), "PIPE_DELIMITED", server, true, null, 0, 0).ingested());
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
        pipeline(7).ingest(new BufferedReader(new StringReader(content)), "PIPE_DELIMITED", "nib-superapp-srv01", true, null, 0, 0);
        List<Long> ids = logRepo.findAll().stream().map(LogEntry::getId).toList();
        assertEquals(20, new HashSet<>(ids).size());
        assertTrue(ids.stream().allMatch(id -> id > 0));
        long seedAfter = jdbc.queryForObject("SELECT next_val FROM id_generators WHERE gen_name = 'logs'", Long.class);
        assertTrue(seedAfter >= seedBefore, "generator row must never move backwards");
    }
}
