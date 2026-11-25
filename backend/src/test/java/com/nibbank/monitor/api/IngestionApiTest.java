package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.IngestionJob.Source;
import com.nibbank.monitor.entity.IngestionJob.Status;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.IngestionJobRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.service.IngestionRuleService;
import com.nibbank.monitor.service.RuleAlertPublisher;
import com.nibbank.monitor.service.ingestion.IngestionDispatcher;
import com.nibbank.monitor.service.ingestion.IngestionStatusService;
import com.nibbank.monitor.service.watcher.ScheduledLogWatcher;
import com.nibbank.monitor.service.watcher.WatchFolderLayout;
import com.nibbank.monitor.service.watcher.WatchFolders;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Ingestion API: job history filters, operator retry, the status view and the folder-path alert rules. */
class IngestionApiTest extends AbstractIntegrationTest {

    private static final String PIPE = "2026-10-01 10:00:01.000 | INFO | nib-superapp-srv01 | TransferService | TX-RT-1 | - | - | 10.00 | ok\n";

    @Autowired IngestionJobRepository jobRepo;
    @Autowired ServerNodeRepository nodes;
    @Autowired ScheduledLogWatcher watcher;
    @Autowired WatchFolders folders;
    @Autowired IngestionDispatcher dispatcher;
    @Autowired RuleAlertPublisher publisher;
    @Autowired IngestionStatusService statusService;
    @Autowired Clock clock;

    private final WatchFolderLayout layout = new WatchFolderLayout(Paths.get("./test-watch/incoming"));
    private final List<Path> created = new ArrayList<>();

    @AfterEach
    void cleanFiles() throws Exception {
        for (Path p : created) {
            Files.deleteIfExists(p);
        }
        for (String bucket : List.of(WatchFolderLayout.PROCESSED, WatchFolderLayout.PROCESSING, WatchFolderLayout.DUPLICATES)) {
            Path dir = layout.root().resolve(bucket);
            if (Files.isDirectory(dir)) {
                try (var s = Files.walk(dir)) {
                    for (Path p : s.filter(Files::isRegularFile).toList()) {
                        Files.deleteIfExists(p);
                    }
                }
            }
        }
    }

    /** A finished watcher job whose file sits in failed/ or rejected/. */
    private IngestionJob archivedJob(Status status, String node, String reason, String bucket, String name, String content) throws Exception {
        IngestionJob job = new IngestionJob(Source.WATCHER, name, node, node == null ? null : "PIPE_DELIMITED", true,
            null, content.length(), null);
        job.setStatus(status);
        job.setReasonCode(reason);
        job.setSourcePath((node == null ? "" : node + "/") + name);
        job.setFinishedAt(LocalDateTime.now(clock));
        job = jobRepo.save(job);
        Path file = layout.archiveTarget(bucket, node, job.getId(), name).toAbsolutePath().normalize();
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        created.add(file);
        job.setArchivePath(file.toString());
        return jobRepo.save(job);
    }

    private IngestionJob awaitFinal(long id) {
        IngestionJob[] last = new IngestionJob[1];
        org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(30)).until(() -> {
            last[0] = jobRepo.findById(id).orElseThrow();
            return last[0].getStatus().isTerminal();
        });
        return last[0];
    }

    @Test
    @DisplayName("A failed delivery is retried as a new job that ingests it; a second retry is refused (JOB_SUPERSEDED)")
    void retryFailedDelivery() throws Exception {
        IngestionJob failed = archivedJob(Status.FAILED, "nib-superapp-srv01", "DATABASE_UNAVAILABLE", WatchFolderLayout.FAILED, "app.log", PIPE);

        MvcResult res = mvc.perform(post("/api/ingestion/jobs/" + failed.getId() + "/retry").with(as("emeliya"))).andReturn();
        assertEquals(202, res.getResponse().getStatus(), res.getResponse().getContentAsString());
        JsonNode next = body(res);
        assertEquals(failed.getId(), next.get("retryOfJobId").asLong());
        assertFalse(res.getResponse().getContentAsString().contains(layout.root().toString()), "no server paths in responses");

        assertEquals(Status.COMPLETED, awaitFinal(next.get("id").asLong()).getStatus());
        assertEquals(1, logRepo.count());
        assertNull(jobRepo.findById(failed.getId()).orElseThrow().getArchivePath(), "the old job no longer owns the file");

        MvcResult again = mvc.perform(post("/api/ingestion/jobs/" + failed.getId() + "/retry").with(as("emeliya"))).andReturn();
        assertEquals(409, again.getResponse().getStatus());
        assertEquals("JOB_SUPERSEDED", body(again).get("code").asText());
    }

    @Test
    @DisplayName("An unattributed file is retried for the node the operator chooses; the node is required")
    void retryUnroutedWithNodeChoice() throws Exception {
        IngestionJob rejected = archivedJob(Status.REJECTED, null, "UNKNOWN_NODE", WatchFolderLayout.REJECTED, "gateway.log", PIPE);
        JsonNode listed = body(mvc.perform(get("/api/ingestion/jobs/" + rejected.getId()).with(as("emeliya"))).andReturn());
        assertTrue(listed.get("retryable").asBoolean());
        assertTrue(listed.get("nodeChoiceRequired").asBoolean());

        assertEquals(400, statusOf(post("/api/ingestion/jobs/" + rejected.getId() + "/retry").with(as("emeliya"))));
        assertEquals(400, statusOf(post("/api/ingestion/jobs/" + rejected.getId() + "/retry").param("serverName", "nib-nope").with(as("emeliya"))));
        MvcResult res = mvc.perform(post("/api/ingestion/jobs/" + rejected.getId() + "/retry")
            .param("serverName", "nib-superapp-srv01").with(as("emeliya"))).andReturn();
        assertEquals(202, res.getResponse().getStatus(), res.getResponse().getContentAsString());
        assertEquals("nib-superapp-srv01", body(res).get("serverName").asText());
        assertEquals(Status.COMPLETED, awaitFinal(body(res).get("id").asLong()).getStatus());
    }

    @Test
    @DisplayName("Refusals: unsafe rejections are final, uploads must be re-uploaded, paths outside the archives are never used")
    void retryRefusals() throws Exception {
        IngestionJob binary = archivedJob(Status.REJECTED, "nib-superapp-srv01", "BINARY_FILE", WatchFolderLayout.REJECTED, "b.log", PIPE);
        MvcResult r1 = mvc.perform(post("/api/ingestion/jobs/" + binary.getId() + "/retry").with(as("emeliya"))).andReturn();
        assertEquals(409, r1.getResponse().getStatus());
        assertEquals("JOB_NOT_RETRYABLE", body(r1).get("code").asText());

        IngestionJob upload = new IngestionJob(Source.UPLOAD, "u.log", "nib-superapp-srv01", "PIPE_DELIMITED", true, "d".repeat(64), 10, "emeliya");
        upload.setStatus(Status.FAILED);
        upload = jobRepo.save(upload);
        MvcResult r2 = mvc.perform(post("/api/ingestion/jobs/" + upload.getId() + "/retry").with(as("emeliya"))).andReturn();
        assertEquals("RE_UPLOAD_REQUIRED", body(r2).get("code").asText());

        Path outside = Files.writeString(Files.createTempFile("outside", ".log"), PIPE);
        created.add(outside);
        IngestionJob forged = new IngestionJob(Source.WATCHER, "x.log", "nib-superapp-srv01", "PIPE_DELIMITED", true, null, 10, null);
        forged.setStatus(Status.FAILED);
        forged.setArchivePath(outside.toString());
        forged = jobRepo.save(forged);
        MvcResult r3 = mvc.perform(post("/api/ingestion/jobs/" + forged.getId() + "/retry").with(as("emeliya"))).andReturn();
        assertEquals("FILE_GONE", body(r3).get("code").asText());
        assertTrue(Files.exists(outside), "a file outside the watch folders' archives is never touched");

        assertEquals(403, statusOf(post("/api/ingestion/jobs/" + binary.getId() + "/retry").with(as("taye"))));
        assertEquals(403, statusOf(post("/api/ingestion/jobs/" + binary.getId() + "/retry").with(as("hilwa"))));
        assertEquals(404, statusOf(post("/api/ingestion/jobs/999999/retry").with(as("emeliya"))));
    }

    @Test
    @DisplayName("Job history filters: status list, source, node (incl. _unrouted), period and file name")
    void listFilters() throws Exception {
        archivedJob(Status.FAILED, "nib-superapp-srv01", "X", WatchFolderLayout.FAILED, "alpha.log", PIPE);
        archivedJob(Status.REJECTED, null, "UNKNOWN_NODE", WatchFolderLayout.REJECTED, "beta_%.log", PIPE);
        IngestionJob upload = new IngestionJob(Source.UPLOAD, "gamma.log", "nib-wso2-esb01", "XML_BRACKETED", true, "e".repeat(64), 10, "emeliya");
        upload.setStatus(Status.COMPLETED);
        jobRepo.save(upload);

        assertEquals(2, total("?status=FAILED,REJECTED"));
        assertEquals(1, total("?source=UPLOAD"));
        assertEquals(1, total("?serverName=_unrouted"));
        assertEquals(1, total("?serverName=nib-superapp-srv01"));
        MvcResult byName = mvc.perform(get("/api/ingestion/jobs").param("q", "BETA_%").with(as("emeliya"))).andReturn();
        assertEquals(1, body(byName).get("totalItems").asInt(), "the % and _ in a file name are matched literally");
        MvcResult wildcard = mvc.perform(get("/api/ingestion/jobs").param("q", "%").with(as("emeliya"))).andReturn();
        assertEquals(1, body(wildcard).get("totalItems").asInt(), "'%' is not a wildcard");
        assertEquals(3, total("?from=" + LocalDateTime.now(clock).toLocalDate() + "&to=" + LocalDateTime.now(clock).toLocalDate()));
        assertEquals(0, total("?to=2000-01-01"));
        assertEquals(400, statusOf(get("/api/ingestion/jobs").param("status", "BOGUS").with(as("emeliya"))));
        assertEquals(400, statusOf(get("/api/ingestion/jobs").param("from", "yesterday").with(as("emeliya"))));
        assertEquals(403, statusOf(get("/api/ingestion/jobs").with(as("taye"))));
    }

    private int total(String query) throws Exception {
        MvcResult r = mvc.perform(get("/api/ingestion/jobs" + query).with(as("emeliya"))).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return body(r).get("totalItems").asInt();
    }

    @Test
    @DisplayName("Status view: every node with its backlog and recent outcomes, workers and disks — no server paths")
    void statusView() throws Exception {
        archivedJob(Status.FAILED, "nib-superapp-srv01", "X", WatchFolderLayout.FAILED, "s.log", PIPE);
        MvcResult r = mvc.perform(get("/api/ingestion/status").with(as("emeliya"))).andReturn();
        assertEquals(200, r.getResponse().getStatus());
        JsonNode s = body(r);
        assertEquals(nodes.count(), s.get("nodes").size());
        JsonNode superapp = null;
        for (JsonNode n : s.get("nodes")) {
            if ("nib-superapp-srv01".equals(n.get("name").asText())) {
                superapp = n;
            }
        }
        assertNotNull(superapp);
        assertEquals(1, superapp.get("failed24h").asInt());
        assertTrue(s.get("workers").get("total").asInt() >= 1);
        assertTrue(s.get("disks").size() >= 2);
        assertFalse(r.getResponse().getContentAsString().contains(layout.root().toAbsolutePath().toString()));
        assertEquals(403, statusOf(get("/api/ingestion/status").with(as("taye"))));
    }

    @Test
    @DisplayName("Rules: a node silent for twice its delivery interval, and low disk space, raise de-duplicated alerts")
    void ingestionRules() {
        ServerNode t24 = nodes.findByName("nib-t24-core01").orElseThrow();
        Integer interval = t24.getExpectedIntervalMinutes();
        LocalDateTime received = t24.getLastFileReceivedAt();
        t24.setExpectedIntervalMinutes(10);
        t24.setLastFileReceivedAt(LocalDateTime.now(clock).minusMinutes(25));
        nodes.save(t24);
        try {
            IngestionStatusService tinyDisk = new IngestionStatusService(nodes, jobRepo, watcher, folders, dispatcher, clock, Long.MAX_VALUE, "./data/spool");
            IngestionRuleService rules = new IngestionRuleService(nodes, watcher, tinyDisk, publisher, clock, true, 30);
            List<AlertEvent> raised = rules.evaluate();
            assertTrue(raised.stream().anyMatch(a -> "SILENCE:nib-t24-core01".equals(a.getRuleKey())));
            assertTrue(raised.stream().anyMatch(a -> a.getRuleKey().startsWith("DISK_LOW:") && "nib-monitor".equals(a.getServerName())));
            assertTrue(rules.evaluate().isEmpty(), "open alerts are not raised again");
        } finally {
            t24 = nodes.findByName("nib-t24-core01").orElseThrow();
            t24.setExpectedIntervalMinutes(interval);
            t24.setLastFileReceivedAt(received);
            nodes.save(t24);
        }
    }
}
