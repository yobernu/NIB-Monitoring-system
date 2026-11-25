package com.nibbank.monitor.mysql;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.service.ingestion.IngestionDispatcher;
import com.nibbank.monitor.service.ingestion.IngestionJobRegistry;
import com.nibbank.monitor.service.ingestion.IngestionJobService;
import com.nibbank.monitor.service.watcher.WatchFolderLayout;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.BufferedWriter;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Phase 3 load test (roadmap: "1M lines without OOM, /api/logs p95 ≤ 250 ms"). MySQL only, opt-in:
 * <pre>
 * NIB_LOADTEST_MYSQL_URL='jdbc:mysql://localhost:3306/nib_load?createDatabaseIfNotExist=true&amp;useSSL=false&amp;allowPublicKeyRetrieval=true&amp;serverTimezone=UTC' \
 * NIB_LOADTEST_LINES=1000000 mvn test -Dtest=IngestionLoadTest
 * </pre>
 * Generates multi-hop traffic for the four nodes (with noise and failures), ingests it through the real job
 * pipeline, then measures API latencies. The schema is TRUNCATED first: use a scratch database.
 * The report is printed and written to target/load-test-report.md.
 */
@SpringBootTest(properties = "nib.cache.stats-ttl=0s")
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "NIB_LOADTEST_MYSQL_URL", matches = "jdbc:mysql:.+")
class IngestionLoadTest {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final String[] PURPOSES = {
        "Customer transfer initiated", "Airtime topup request", "Merchant payment authorised",
        "Bill payment for invoice", "Interbank transfer to EthSwitch IPS", "Wallet cash-out request"};

    @DynamicPropertySource
    static void mysql(DynamicPropertyRegistry registry) {
        MySqlTestSupport.register(registry, "NIB_LOADTEST_MYSQL_URL");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired IngestionJobRegistry registry;
    @Autowired IngestionDispatcher dispatcher;
    @Autowired IngestionJobRepository jobRepo;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    @Test
    void ingestAndQueryAtScale() throws Exception {
        int lines = Integer.parseInt(MySqlTestSupport.envOr("NIB_LOADTEST_LINES", "1000000"));
        truncateTelemetry();
        Path dir = Files.createTempDirectory("nib-load");
        Map<String, Path> files = generate(dir, lines);
        long generatedLines = 0;
        for (Path p : files.values()) {
            try (var s = Files.lines(p)) {
                generatedLines += s.count();
            }
        }

        // ---- ingestion through the folder path: claimed like the watcher does, run by the dispatcher (≤ 1 job per node)
        StringBuilder report = new StringBuilder("# NiB Monitor — ingestion & query load test\n\n");
        report.append("| Node file | Lines | Stored | Filtered | Seconds | Lines/s |\n|---|---:|---:|---:|---:|---:|\n");
        WatchFolderLayout layout = new WatchFolderLayout(Files.createTempDirectory(dir, "watch"));
        layout.prepare();
        long started = System.nanoTime();
        List<Long> jobIds = new ArrayList<>();
        for (Map.Entry<String, Path> e : files.entrySet()) {
            Path f = e.getValue();
            IngestionJobRegistry.Claim claim = registry.claimWatcherFile(layout, f.getFileName().toString(), e.getKey(),
                format(e.getKey()), IngestionJobService.sha256(f), Files.size(f), e.getKey() + "/" + f.getFileName(), java.util.Map.of());
            WatchFolderLayout.moveAtomically(f, Path.of(claim.job().getSpoolPath()));
            registry.claimed(claim.job().getId());
            jobIds.add(claim.job().getId());
        }
        dispatcher.wakeUp();
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofHours(2)).pollInterval(java.time.Duration.ofSeconds(1))
            .until(() -> jobIds.stream().allMatch(id -> jobRepo.findById(id).orElseThrow().getStatus().isTerminal()));
        long stored = 0;
        for (Long id : jobIds) {
            IngestionJob done = jobRepo.findById(id).orElseThrow();
            assertEquals(IngestionJob.Status.COMPLETED, done.getStatus(), done.getErrorMessage());
            double sec = java.time.Duration.between(done.getStartedAt(), done.getFinishedAt()).toMillis() / 1000.0;
            stored += done.getIngestedCount();
            report.append(String.format("| %s | %,d | %,d | %,d | %.1f | %,.0f |%n", done.getServerName(), done.getLinesRead(),
                done.getIngestedCount(), done.getFilteredCount(), sec, done.getLinesRead() / Math.max(sec, 0.001)));
        }
        double totalSec = (System.nanoTime() - started) / 1e9;
        long rows = jdbc.queryForObject("SELECT COUNT(*) FROM logs", Long.class);
        long traces = jdbc.queryForObject("SELECT COUNT(*) FROM transaction_traces", Long.class);
        long hops = jdbc.queryForObject("SELECT COUNT(*) FROM transaction_hops", Long.class);
        long peakHeap = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP && pool.getPeakUsage() != null) {
                peakHeap += pool.getPeakUsage().getUsed();
            }
        }
        report.append(String.format("%nTotal: %,d lines read, %,d stored in %.1f s (%,.0f lines/s). Rows: %,d logs, %,d traces, %,d hops. "
                + "Peak heap %,d MB of %,d MB max.%n%n", generatedLines, stored, totalSec, generatedLines / totalSec, rows, traces, hops,
            peakHeap / 1_048_576, Runtime.getRuntime().maxMemory() / 1_048_576));
        assertEquals(stored, rows, "every stored line is in the table exactly once");

        // ---- query latency
        String token = MySqlTestSupport.login(mvc, mapper, "emeliya", "NibOperator2026!");
        String someTx = jdbc.queryForObject("SELECT transaction_id FROM logs WHERE transaction_id IS NOT NULL ORDER BY id DESC LIMIT 1", String.class);
        String someAccount = jdbc.queryForObject("SELECT account_number FROM logs WHERE account_number IS NOT NULL ORDER BY id LIMIT 1 OFFSET 5000", String.class);
        Map<String, String> paged = new LinkedHashMap<>();
        paged.put("Logs: newest page", "/api/logs?page=0&size=25");
        paged.put("Logs: page 200 (offset 5,000)", "/api/logs?page=200&size=25");
        paged.put("Logs: by node", "/api/logs?serverName=nib-wso2-esb01&size=25");
        paged.put("Logs: ERROR level", "/api/logs?logLevel=ERROR&size=25");
        paged.put("Logs: business only", "/api/logs?businessOnly=true&size=25");
        paged.put("Logs: online + WARN", "/api/logs?isOnline=true&logLevel=WARN&size=25");
        paged.put("Search: transaction prefix", "/api/logs?size=25&searchIn=TRANSACTION&search=" + someTx.substring(0, someTx.length() - 2));
        paged.put("Search: exact account", "/api/logs?size=25&search=" + someAccount);
        paged.put("Search: rare word", "/api/logs?size=25&search=insufficient");
        paged.put("Search: two words", "/api/logs?size=25&search=interbank%20ethswitch");
        paged.put("Search: very common word", "/api/logs?size=25&search=customer");
        paged.put("Transactions: newest page", "/api/transactions?page=0&size=25");
        paged.put("Alerts: newest page", "/api/alerts?page=0&size=25");
        Map<String, String> aggregates = new LinkedHashMap<>();
        aggregates.put("Stats: log counters (uncached)", "/api/logs/stats");
        aggregates.put("Stats: transaction counters (uncached)", "/api/transactions/stats");
        aggregates.put("Trend: 24h", "/api/logs/stats/timeseries?range=24h");
        aggregates.put("Trend: 30d", "/api/logs/stats/timeseries?range=30d");
        aggregates.put("Servers list", "/api/servers");

        report.append("| Query | p50 ms | p95 ms | max ms |\n|---|---:|---:|---:|\n");
        Map<String, double[]> results = new LinkedHashMap<>();
        for (Map<String, String> group : List.of(paged, aggregates)) {
            for (Map.Entry<String, String> q : group.entrySet()) {
                double[] r = measure(q.getValue(), token);
                results.put(q.getKey(), r);
                report.append(String.format("| %s | %.0f | %.0f | %.0f |%n", q.getKey(), r[0], r[1], r[2]));
            }
        }
        System.out.println(report);
        Files.writeString(Paths.get(System.getProperty("user.dir")).resolve("../load-test-report.md").normalize(), report.toString());

        for (String name : List.of("Logs: newest page", "Logs: page 200 (offset 5,000)", "Logs: by node", "Logs: ERROR level",
                "Logs: business only", "Search: transaction prefix", "Search: exact account", "Search: rare word")) {
            assertTrue(results.get(name)[1] <= 250, name + " p95 " + results.get(name)[1] + " ms > 250 ms");
        }
    }

    private double[] measure(String url, String token) throws Exception {
        for (int i = 0; i < 5; i++) {
            call(url, token);
        }
        List<Double> samples = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            long t0 = System.nanoTime();
            call(url, token);
            samples.add((System.nanoTime() - t0) / 1e6);
        }
        samples.sort(null);
        return new double[] {samples.get(19), samples.get(37), samples.get(39)};
    }

    private void call(String url, String token) throws Exception {
        int status = mvc.perform(get(url).header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus();
        assertEquals(200, status, url);
    }

    private void truncateTelemetry() {
        jdbc.execute((ConnectionCallback<Void>) c -> {
            try (var s = c.createStatement()) {
                s.execute("SET FOREIGN_KEY_CHECKS = 0");
                for (String t : List.of("transaction_hops", "transaction_traces", "alerts", "logs", "ingestion_jobs", "incidents")) {
                    s.execute("TRUNCATE TABLE " + t);
                }
                s.execute("SET FOREIGN_KEY_CHECKS = 1");
            }
            return null;
        });
        jdbc.update("UPDATE servers SET total_log_count = 0, error_log_count = 0, status = 'ONLINE'");
    }

    private static String format(String server) {
        return switch (server) {
            case "nib-superapp-srv01" -> "PIPE_DELIMITED";
            case "nib-t24-core01" -> "STRUCTURED_TEXT";
            default -> "XML_BRACKETED";
        };
    }

    /**
     * About {@code lines} physical lines over 30 days, shaped like the real deliveries: the SuperApp file in NLog layout
     * with CRLF line ends, a pretty-printed JSON payload on every fifth entry (customer fields only there) and EF Core
     * DEBUG chatter with its SQL (filtered); WSO2 / EthSwitch bracketed XML; T24 structured text; Java and .NET stack
     * traces on failures.
     */
    private static Map<String, Path> generate(Path dir, int lines) throws Exception {
        int transactions = (int) Math.round(lines / 5.6);
        LocalDateTime base = LocalDateTime.now().minusDays(30);
        double stepMs = 30.0 * 24 * 3600 * 1000 / transactions;
        DateTimeFormatter nlog = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSS");
        Map<String, Path> files = new LinkedHashMap<>();
        for (String s : List.of("nib-superapp-srv01", "nib-wso2-esb01", "nib-t24-core01", "nib-ethswitch-gw01")) {
            files.put(s, dir.resolve(s + ".log"));
        }
        try (BufferedWriter superapp = Files.newBufferedWriter(files.get("nib-superapp-srv01"), StandardCharsets.UTF_8);
             BufferedWriter wso2 = Files.newBufferedWriter(files.get("nib-wso2-esb01"), StandardCharsets.UTF_8);
             BufferedWriter t24 = Files.newBufferedWriter(files.get("nib-t24-core01"), StandardCharsets.UTF_8);
             BufferedWriter ips = Files.newBufferedWriter(files.get("nib-ethswitch-gw01"), StandardCharsets.UTF_8)) {
            for (int i = 0; i < transactions; i++) {
                LocalDateTime t0 = base.plusNanos((long) (i * stepMs) * 1_000_000L);
                String tx = String.format("TX-LT-%08d", i);
                String phone = String.format("+2519%08d", i % 100_000_000);
                String account = String.format("7000%08d", (i * 7919L) % 100_000_000);
                String amount = String.format("%d.%02d", 10 + (i % 5000), i % 100);
                String purpose = PURPOSES[i % PURPOSES.length];
                boolean failed = i % 33 == 0;
                boolean critical = i % 211 == 0;
                superapp.write(t0.format(nlog) + "|1001|INFO|Nib.Api.TransferController|" + purpose + " by customer " + tx + "\r\n");
                if (i % 5 == 0) {
                    superapp.write("{\r\n  \"phoneNumber\": \"" + phone + "\",\r\n  \"accountNumber\": \"" + account
                        + "\",\r\n  \"amount\": \"" + amount + "\"\r\n}\r\n");
                }
                if (i % 10 == 0) {
                    superapp.write(t0.plusNanos(5_000_000).format(nlog) + "|20101|DEBUG|Microsoft.EntityFrameworkCore.Database.Command|Executed DbCommand (3ms)\r\n"
                        + "SELECT \"t\".\"Id\", \"t\".\"Amount\" FROM \"Transfers\" AS \"t\"\r\n");
                }
                wso2.write("[" + t0.plusNanos(120_000_000).format(TS) + "] [INFO] [nib-wso2-esb01] [MediatorService] <TransactionId>" + tx
                    + "</TransactionId><PhoneNumber>" + phone + "</PhoneNumber><SenderAccount>" + account + "</SenderAccount><Amount>" + amount
                    + "</Amount><Message>" + purpose + " routed to T24 core</Message>");
                wso2.newLine();
                t24.write(t0.plusNanos(900_000_000).format(TS) + (failed ? " [ERROR] " : " [INFO] ") + "nib-t24-core01 T24Posting: " + tx
                    + (failed ? " debit rejected: Insufficient funds (51)" : " Account " + account + " debited " + amount + " ETB ledger updated"));
                t24.newLine();
                if (failed) {
                    t24.write("com.temenos.t24.PostingException: insufficient funds");
                    t24.newLine();
                    t24.write("\tat com.temenos.t24.Posting.debit(Posting.java:42)");
                    t24.newLine();
                }
                ips.write("[" + t0.plusSeconds(1).format(TS) + "] [" + (critical ? "CRITICAL" : "INFO") + "] [nib-ethswitch-gw01] [IpsProtocolHandler] <TransactionId>"
                    + tx + "</TransactionId><SenderAccount>" + account + "</SenderAccount><Amount>" + amount + "</Amount><ResponseCode>"
                    + (critical ? "96" : "00") + "</ResponseCode><Message>" + (critical ? "National switch link dropped" : "Interbank transaction authorized by EthSwitch")
                    + "</Message>");
                ips.newLine();
            }
        }
        return files;
    }
}
