package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** FR-1.2 upload, FR-3.1/3.3 log viewer filters, FR-7.2 stats, FR-7.3 simulation. */
class LogApiTest extends AbstractIntegrationTest {

    @Autowired ServerNodeRepository serverRepo;

    static final String TX_A_LINE = "2026-10-01 10:00:01.000 | INFO | nib-superapp-srv01 | TransferService | TX-A-100 | +251911223344 | 700012345678 | 100.00 | Customer transfer alpha";
    static final String TX_B_LINE = "2026-10-01 10:00:02.000 | ERROR | nib-superapp-srv01 | TransferService | TX-B-200 | +251922334455 | 700023456789 | 200.00 | Customer transfer beta failed";
    static final String INFRA_LINE = "2026-10-01 10:00:03.000 | INFO | nib-superapp-srv01 | HealthCheckService | Heartbeat OK";
    static final String NA_LINE = "2026-10-01 10:00:04.000 | WARN | nib-superapp-srv01 | BatchService | N/A | - | - | - | Nightly batch delayed";
    static final String WSO2_INFRA = "[2026-10-01 10:00:05.000] [WARN] [nib-wso2-esb01] [Synapse] Thread pool 80% capacity";

    private MvcResult getLogs(String query) throws Exception {
        return mvc.perform(get("/api/logs" + query).with(as("emeliya"))).andExpect(status().isOk()).andReturn();
    }

    private List<String> txIds(JsonNode body) {
        List<String> ids = new ArrayList<>();
        body.get("logs").forEach(n -> ids.add(n.get("transactionId").isNull() ? null : n.get("transactionId").asText()));
        return ids;
    }

    @Nested
    @DisplayName("GET /api/logs — Log Viewer")
    class Viewer {

        @BeforeEach
        void seed() {
            ingestPipe(TX_A_LINE, true);
            ingestPipe(TX_B_LINE, true);
            ingestPipe(INFRA_LINE, false);
            ingestPipe(NA_LINE, false);
            ingest(WSO2_INFRA, "XML_BRACKETED", "nib-wso2-esb01", false);
        }

        @Test
        void returnsPagedEnvelope() throws Exception {
            JsonNode b = body(getLogs("?page=0&size=2"));
            assertEquals(2, b.get("logs").size());
            assertEquals(0, b.get("currentPage").asInt());
            assertEquals(5, b.get("totalItems").asInt());
            assertEquals(3, b.get("totalPages").asInt());
        }

        @Test
        void lastPageAndOutOfRangePage() throws Exception {
            assertEquals(1, body(getLogs("?page=2&size=2")).get("logs").size());
            JsonNode beyond = body(getLogs("?page=50&size=2"));
            assertEquals(0, beyond.get("logs").size());
            assertEquals(5, beyond.get("totalItems").asInt());
        }

        @Test
        void defaultSortIsNewestFirst() throws Exception {
            JsonNode logs = body(getLogs("")).get("logs");
            assertTrue(logs.get(0).get("timestamp").asText().startsWith("2026-10-01T10:00:05"));
            assertTrue(logs.get(4).get("timestamp").asText().startsWith("2026-10-01T10:00:01"));
        }

        @Test
        void ascendingSort() throws Exception {
            JsonNode logs = body(getLogs("?direction=asc")).get("logs");
            assertTrue(logs.get(0).get("timestamp").asText().startsWith("2026-10-01T10:00:01"));
        }

        @Test
        void filterByServerAndAllIsIgnored() throws Exception {
            assertEquals(1, body(getLogs("?serverName=nib-wso2-esb01")).get("totalItems").asInt());
            assertEquals(5, body(getLogs("?serverName=ALL")).get("totalItems").asInt());
            assertEquals(0, body(getLogs("?serverName=unknown-node")).get("totalItems").asInt());
        }

        @Test
        void filterByLevel() throws Exception {
            JsonNode b = body(getLogs("?logLevel=ERROR"));
            assertEquals(1, b.get("totalItems").asInt());
            assertEquals("TX-B-200", b.get("logs").get(0).get("transactionId").asText());
        }

        @Test
        void invalidLevelIs400() throws Exception {
            assertEquals(400, statusOf(get("/api/logs?logLevel=BOGUS").with(as("emeliya"))));
        }

        @Test
        @DisplayName("Mode filter: ONLINE (isOnline=true) vs HISTORY (isOnline=false)")
        void modeFilter() throws Exception {
            assertEquals(2, body(getLogs("?isOnline=true")).get("totalItems").asInt());
            assertEquals(3, body(getLogs("?isOnline=false")).get("totalItems").asInt());
        }

        @Test
        @DisplayName("Business Transactions Only excludes null, blank and 'N/A' transaction IDs")
        void businessOnly() throws Exception {
            JsonNode b = body(getLogs("?businessOnly=true"));
            assertEquals(2, b.get("totalItems").asInt());
            assertEquals(Set.of("TX-A-100", "TX-B-200"), new HashSet<>(txIds(b)));
            // legacy alias
            assertEquals(2, body(getLogs("?onlyTransactions=true")).get("totalItems").asInt());
            // false means "no filter"
            assertEquals(5, body(getLogs("?businessOnly=false")).get("totalItems").asInt());
        }

        @Test
        void searchIsCaseInsensitiveAcrossMessageServiceAndTxId() throws Exception {
            assertEquals(List.of("TX-A-100"), txIds(body(getLogs("?search=tx-a-100"))));
            assertEquals(List.of("TX-B-200"), txIds(body(getLogs("?search=BETA"))));
            assertEquals(1, body(getLogs("?search=healthcheck")).get("totalItems").asInt());
            assertEquals(0, body(getLogs("?search=zzz-no-match")).get("totalItems").asInt());
            JsonNode blank = body(mvc.perform(get("/api/logs").param("search", "   ").with(as("emeliya"))).andExpect(status().isOk()).andReturn());
            assertEquals(5, blank.get("totalItems").asInt(), "blank search = no filter");
        }

        @Test
        @DisplayName("FR-3.2: business view requires a Nib 7000-series customer account; the DTO flags verified accounts")
        void businessOnlyRequires7000SeriesAccount() throws Exception {
            ingestPipe("2026-10-01 10:00:06.000 | INFO | nib-superapp-srv01 | TransferService | TX-EXT-1 | +251911000000 | 100012345678 | 5.00 | Foreign account", true);
            ingestPipe("2026-10-01 10:00:07.000 | INFO | nib-superapp-srv01 | TransferService | TX-SHORT-1 | +251911000000 | 70001234 | 5.00 | Truncated account", true);
            JsonNode b = body(getLogs("?businessOnly=true"));
            assertEquals(Set.of("TX-A-100", "TX-B-200"), new HashSet<>(txIds(b)), "non-7000 and malformed accounts are not business records");
            assertTrue(b.get("logs").get(0).get("customerAccountVerified").asBoolean());

            JsonNode all = body(getLogs("?search=TX-EXT-1&searchIn=TRANSACTION"));
            assertFalse(all.get("logs").get(0).get("customerAccountVerified").asBoolean());
            assertEquals("1000****5678", all.get("logs").get(0).get("accountNumber").asText(), "still masked");
        }

        @Test
        void combinedFilters() throws Exception {
            JsonNode b = body(getLogs("?serverName=nib-superapp-srv01&isOnline=true&businessOnly=true&logLevel=INFO"));
            assertEquals(List.of("TX-A-100"), txIds(b));
        }

        @Test
        @DisplayName("Search input with SQL metacharacters is treated as data")
        void searchWithSqlMetacharacters() throws Exception {
            assertEquals(200, statusOf(get("/api/logs").param("search", "' OR 1=1; DROP TABLE logs; --").with(as("emeliya"))));
            assertEquals(5, logRepo.count(), "table must be intact");
        }

        @Test
        @DisplayName("FR-4.1: phone/account are masked in list responses")
        void listMasksPii() throws Exception {
            JsonNode a = body(getLogs("?search=TX-A-100")).get("logs").get(0);
            assertEquals("+2519****3344", a.get("phoneNumber").asText());
            assertEquals("7000****5678", a.get("accountNumber").asText());
        }

        @Test
        void getById() throws Exception {
            LogEntry e = logRepo.findAll().stream().filter(l -> "TX-A-100".equals(l.getTransactionId())).findFirst().orElseThrow();
            JsonNode b = body(mvc.perform(get("/api/logs/" + e.getId()).with(as("taye"))).andExpect(status().isOk()).andReturn());
            assertEquals("TX-A-100", b.get("transactionId").asText());
            assertEquals("7000****5678", b.get("accountNumber").asText());
            assertEquals(404, statusOf(get("/api/logs/999999").with(as("taye"))));
        }

        @Test
        @DisplayName("Robustness: unknown sort field is a client error, not a 500")
        void invalidSortFieldIs4xx() throws Exception {
            int s = statusOf(get("/api/logs?sortBy=passwordHash").with(as("emeliya")));
            assertTrue(s >= 400 && s < 500, "got HTTP " + s);
        }

        @Test
        @DisplayName("Robustness: negative page / zero size are client errors, not 500")
        void invalidPagingIs4xx() throws Exception {
            int neg = statusOf(get("/api/logs?page=-1").with(as("emeliya")));
            int zero = statusOf(get("/api/logs?size=0").with(as("emeliya")));
            assertTrue(neg >= 400 && neg < 500, "page=-1 got HTTP " + neg);
            assertTrue(zero >= 400 && zero < 500, "size=0 got HTTP " + zero);
        }

        @Test
        @DisplayName("Security (NFR-1.4): API responses must not leak plaintext PII via rawLog")
        void noPlaintextPiiInResponse() throws Exception {
            String raw = getLogs("?search=TX-A-100").getResponse().getContentAsString();
            assertFalse(raw.contains("+251911223344"), "plaintext phone in /api/logs response");
            assertFalse(raw.contains("700012345678"), "plaintext account in /api/logs response");
        }
    }

    @Nested
    @DisplayName("GET /api/logs/stats — tickers")
    class Stats {
        @Test
        void countsMatchIngestedData() throws Exception {
            ingestPipe(TX_A_LINE, true);
            ingestPipe(TX_B_LINE, true);                       // ERROR -> 1 alert
            ingestPipe(INFRA_LINE, false);
            // Stored as history (a declared archive): counted on the tickers, but it pages nobody — the failure
            // is over by the time the file arrives, and a back-filled month would otherwise raise a thousand alerts
            ingestPipe("2026-10-01 10:00:09 | CRITICAL | nib-superapp-srv01 | Core | ledger down", false);
            ingest(WSO2_INFRA, "XML_BRACKETED", "nib-wso2-esb01", false);

            JsonNode s = body(mvc.perform(get("/api/logs/stats").with(as("taye"))).andExpect(status().isOk()).andReturn());
            assertEquals(5, s.get("totalLogs").asInt());
            assertEquals(2, s.get("infoCount").asInt());
            assertEquals(1, s.get("warnCount").asInt());
            assertEquals(1, s.get("errorCount").asInt());
            assertEquals(1, s.get("criticalCount").asInt());
            assertEquals(2, s.get("onlineCount").asInt());
            assertEquals(3, s.get("historicalCount").asInt());
            assertEquals(1, s.get("activeAlerts").asInt(), "only the live ERROR alerts; the historical CRITICAL does not");
        }

        @Test
        void emptyDatabaseGivesZeros() throws Exception {
            JsonNode s = body(mvc.perform(get("/api/logs/stats").with(as("taye"))).andExpect(status().isOk()).andReturn());
            assertEquals(0, s.get("totalLogs").asInt());
            assertEquals(0, s.get("activeAlerts").asInt());
        }
    }

    @Nested
    @DisplayName("POST /api/logs/simulate — live simulation")
    class Simulate {
        @Test
        void injectsThreeHopOnlineTransaction() throws Exception {
            JsonNode b = body(mvc.perform(post("/api/logs/simulate").with(as("emeliya"))).andExpect(status().isOk()).andReturn());
            String txId = b.get("transactionId").asText();
            assertTrue(txId.startsWith("TX-LIVE-"));

            List<LogEntry> logs = logRepo.findByTransactionIdOrderByTimestampAsc(txId);
            assertEquals(3, logs.size());
            assertTrue(logs.stream().allMatch(LogEntry::getIsOnline));
            assertEquals(Set.of("nib-superapp-srv01", "nib-wso2-esb01", "nib-t24-core01"),
                new HashSet<>(logs.stream().map(LogEntry::getServerName).toList()));

            TransactionTrace trace = traceRepo.findByTransactionId(txId).orElseThrow();
            assertEquals("SUCCESS", trace.getStatus());
            assertEquals(3, trace.getHops().size());
        }
    }

    @Nested
    @DisplayName("POST /api/logs/upload — asynchronous ingestion jobs")
    class Upload {

        private MockMultipartFile file(String name, String content) {
            return new MockMultipartFile("file", name, "text/plain", content.getBytes(StandardCharsets.UTF_8));
        }

        @Test
        @DisplayName("202 with a job; the job ingests every line and attributes it to the node")
        void ingestsLinesAndAttributesToServer() throws Exception {
            String content = String.join("\n", TX_A_LINE, TX_B_LINE, INFRA_LINE);
            MvcResult accepted = mvc.perform(multipart("/api/logs/upload").file(file("superapp.log", content))
                    .param("serverName", "nib-superapp-srv01").with(as("emeliya")))
                .andExpect(status().isAccepted()).andReturn();
            JsonNode b = body(accepted);
            assertEquals("QUEUED", b.get("status").asText());
            assertEquals("nib-superapp-srv01", b.get("serverName").asText());
            assertEquals("superapp.log", b.get("fileName").asText());
            assertTrue(b.get("message").asText().contains("job #" + b.get("jobId").asLong()));
            assertFalse(b.toString().contains("spool"), "server-side paths must not be exposed");

            JsonNode job = awaitJob(b.get("jobId").asLong(), "emeliya");
            assertEquals("COMPLETED", job.get("status").asText());
            assertEquals(3, job.get("ingestedCount").asInt());
            assertEquals(100, job.get("progressPercent").asInt());
            assertEquals("UPLOAD", job.get("source").asText());
            assertEquals("emeliya", job.get("createdBy").asText());
            assertEquals(3, logRepo.count());
            assertTrue(logRepo.findAll().stream().allMatch(LogEntry::getIsOnline));
        }

        @Test
        @DisplayName("Continuation lines stay with their entry; framework chatter is counted as filtered, not stored")
        void skipsBlankAndNoise() throws Exception {
            String efCore = "2026-10-01 10:00:01.5000|20101|DEBUG|Microsoft.EntityFrameworkCore.Database.Command|Executed DbCommand (3ms)";
            String content = TX_A_LINE + "\n\n   \n   at System.Net.Http.HttpClient.SendAsync()\n--- End of stack trace from previous location ---\n"
                + efCore + "\nSELECT \"t\".\"Id\" FROM \"Transfers\" AS \"t\"\n" + TX_B_LINE + "\n";
            JsonNode job = uploadAndWait(file("x.log", content), "nib-superapp-srv01", "emeliya");
            assertEquals(2, job.get("ingestedCount").asInt());
            assertEquals(1, job.get("filteredCount").asInt());
            assertEquals(0, job.get("skippedCount").asInt());
            assertEquals(content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, job.get("processedBytes").asLong());
            assertEquals(2, logRepo.count());
            LogEntry alpha = logRepo.findByTransactionIdOrderByTimestampAsc("TX-A-100").get(0);
            assertTrue(alpha.getExceptionDetails().contains("System.Net.Http.HttpClient.SendAsync"), "the stack trace belongs to its entry");
        }

        @Test
        @DisplayName("A file that is not in the node's format is REJECTED (FORMAT_MISMATCH) and nothing is stored")
        void wrongFormatIsRejected() throws Exception {
            JsonNode job = uploadAndWait(file("pipe.log", TX_A_LINE + "\n" + TX_B_LINE), "nib-wso2-esb01", "emeliya");
            assertEquals("REJECTED", job.get("status").asText());
            assertEquals("FORMAT_MISMATCH", job.get("reasonCode").asText());
            assertTrue(job.get("errorMessage").asText().contains("XML_BRACKETED"));
            assertEquals(0, logRepo.count());
        }

        @Test
        @DisplayName("Windows CRLF line endings and UTF-8 BOM are handled")
        void crlfAndBom() throws Exception {
            String content = "\uFEFF" + TX_A_LINE + "\r\n" + TX_B_LINE + "\r\n";
            JsonNode job = uploadAndWait(file("x.log", content), "nib-superapp-srv01", "emeliya");
            assertEquals(2, job.get("ingestedCount").asInt());
            assertTrue(logRepo.findAll().stream().noneMatch(l -> l.getMessage().endsWith("\r")));
            LogEntry first = logRepo.findByTransactionIdOrderByTimestampAsc("TX-A-100").get(0);
            assertEquals(java.time.LocalDateTime.of(2026, 10, 1, 10, 0, 1), first.getTimestamp(),
                "UTF-8 BOM on the first line corrupted its timestamp (fell back to 'now')");
        }

        @Test
        @DisplayName("The node must be named: no file-name guessing, no 'ALL', no unknown node")
        void missingServerNameIs400() throws Exception {
            String wso2 = "[2026-10-01 10:00:00.000] [INFO] [nib-wso2-esb01] [Med] <TransactionId>TX-U-1</TransactionId>";
            MvcResult none = mvc.perform(multipart("/api/logs/upload").file(file("wso2carbon.log", wso2)).with(as("emeliya"))).andReturn();
            assertEquals(400, none.getResponse().getStatus());
            assertTrue(body(none).get("message").asText().contains("serverName"));
            assertEquals(400, statusOf(multipart("/api/logs/upload").file(file("t24_eod.log", "x")).param("serverName", "ALL").with(as("emeliya"))));
            assertEquals(400, statusOf(multipart("/api/logs/upload").file(file("t24_eod.log", "x")).param("serverName", "nib-unknown").with(as("emeliya"))));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ingestion_jobs WHERE file_name IN ('wso2carbon.log', 't24_eod.log')", Long.class));
        }

        @Test
        void emptyFileIs400() throws Exception {
            assertEquals(400, statusOf(multipart("/api/logs/upload").file(file("empty.log", "")).param("serverName", "nib-superapp-srv01").with(as("emeliya"))));
        }

        @Test
        void missingFilePartIs400() throws Exception {
            assertEquals(400, statusOf(multipart("/api/logs/upload").param("serverName", "nib-superapp-srv01").with(as("emeliya"))));
        }

        @Test
        @DisplayName("NFR-3.3: a corrupt line in the middle does not abort the batch")
        void corruptLineDoesNotAbortBatch() throws Exception {
            String content = TX_A_LINE + "\n\u0000\u0001\u0002 garbage \uFFFD | | |\n" + TX_B_LINE;
            JsonNode job = uploadAndWait(file("x.log", content), "nib-superapp-srv01", "emeliya");
            assertEquals("COMPLETED", job.get("status").asText());
            assertTrue(logRepo.findAll().stream().anyMatch(l -> "TX-A-100".equals(l.getTransactionId())));
            assertTrue(logRepo.findAll().stream().anyMatch(l -> "TX-B-200".equals(l.getTransactionId())));
        }

        @Test
        @DisplayName("Path-traversal file name is only a display name; content goes to a server-chosen spool file")
        void pathTraversalFilename() throws Exception {
            JsonNode job = uploadAndWait(file("../../../../etc/passwd.log", TX_A_LINE), "nib-superapp-srv01", "emeliya");
            assertEquals("passwd.log", job.get("fileName").asText());
            assertEquals("nib-superapp-srv01", logRepo.findAll().get(0).getServerName());
        }

        @Test
        @DisplayName("Validation: uploads attributed to a non-existent server node are rejected")
        void unknownServerNameRejected() throws Exception {
            int s = statusOf(multipart("/api/logs/upload").file(file("x.log", INFRA_LINE)).param("serverName", "rogue-node-99").with(as("emeliya")));
            assertEquals(400, s, "logs were attributed to an unregistered node");
        }

        @Test
        @DisplayName("The same file is never ingested twice for a node (409 DUPLICATE_FILE); another node accepts it")
        void duplicateUploadIsRejected() throws Exception {
            String content = TX_A_LINE + "\n" + TX_B_LINE;
            JsonNode first = uploadAndWait(file("a.log", content), "nib-superapp-srv01", "emeliya");
            MvcResult again = mvc.perform(multipart("/api/logs/upload").file(file("renamed.log", content))
                .param("serverName", "nib-superapp-srv01").with(as("emeliya"))).andReturn();
            assertEquals(409, again.getResponse().getStatus());
            JsonNode err = body(again);
            assertEquals("DUPLICATE_FILE", err.get("code").asText());
            assertTrue(err.get("message").asText().contains("job #" + first.get("id").asLong()));
            assertEquals(2, logRepo.count(), "nothing ingested twice");

            ServerNode second = serverRepo.save(new ServerNode("nib-superapp-srv02", "SuperApp 2", "10.10.10.12", "PROD", "ONLINE",
                "CHANNEL_API", "PIPE_DELIMITED", "second channel node"));
            try {
                JsonNode other = uploadAndWait(file("a.log", content), "nib-superapp-srv02", "emeliya");
                assertEquals("COMPLETED", other.get("status").asText());
                assertEquals(2, logRepo.findAll().stream().filter(e -> "nib-superapp-srv02".equals(e.getServerName())).count());
            } finally {
                logRepo.deleteAllInBatch();
                serverRepo.delete(second);
            }
        }

        @Test
        @DisplayName("Spooled copies (customer data at rest) are deleted when the job finishes")
        void spoolIsCleanedUp() throws Exception {
            uploadAndWait(file("x.log", TX_A_LINE), "nib-superapp-srv01", "emeliya");
            java.nio.file.Path spool = java.nio.file.Paths.get("./data/spool");
            if (java.nio.file.Files.isDirectory(spool)) {
                try (var files = java.nio.file.Files.list(spool)) {
                    assertEquals(0, files.count(), "spool files left behind");
                }
            }
        }
    }

    @Nested
    @DisplayName("GET /api/ingestion/jobs")
    class Jobs {

        @Test
        void listNewestFirstWithFilterAndPaging() throws Exception {
            JsonNode a = uploadAndWait(new MockMultipartFile("file", "one.log", "text/plain", TX_A_LINE.getBytes(StandardCharsets.UTF_8)), "nib-superapp-srv01", "emeliya");
            JsonNode b = uploadAndWait(new MockMultipartFile("file", "two.log", "text/plain", TX_B_LINE.getBytes(StandardCharsets.UTF_8)), "nib-superapp-srv01", "emeliya");
            JsonNode list = body(mvc.perform(get("/api/ingestion/jobs").with(as("emeliya"))).andExpect(status().isOk()).andReturn());
            assertEquals(2, list.get("totalItems").asInt());
            assertEquals(b.get("id").asLong(), list.get("jobs").get(0).get("id").asLong());
            assertEquals(a.get("id").asLong(), list.get("jobs").get(1).get("id").asLong());
            assertEquals(2, body(getJobs("?status=completed")).get("totalItems").asInt());
            assertEquals(0, body(getJobs("?status=FAILED")).get("totalItems").asInt());
            assertEquals(1, body(getJobs("?page=0&size=1")).get("jobs").size());
        }

        private MvcResult getJobs(String q) throws Exception {
            return mvc.perform(get("/api/ingestion/jobs" + q).with(as("emeliya"))).andExpect(status().isOk()).andReturn();
        }

        @Test
        void validationAndAccessControl() throws Exception {
            assertEquals(400, statusOf(get("/api/ingestion/jobs?status=DONE").with(as("emeliya"))));
            assertEquals(400, statusOf(get("/api/ingestion/jobs?size=500").with(as("emeliya"))));
            assertEquals(404, statusOf(get("/api/ingestion/jobs/999999").with(as("emeliya"))));
            assertEquals(403, statusOf(get("/api/ingestion/jobs").with(as("taye"))));
            assertEquals(403, statusOf(get("/api/ingestion/jobs").with(as("hilwa"))));
            assertEquals(401, statusOf(get("/api/ingestion/jobs")));
        }
    }
}
