package com.nibbank.monitor.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.repository.*;
import com.nibbank.monitor.service.LogIngestionService;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Shared Spring context for API-level tests (H2, profile "test").
 * Telemetry tables are wiped before every test; seeded users/roles/servers are kept.
 */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class AbstractIntegrationTest {

    /** Seeded personas from DataInitializer (RAD §2). */
    protected static final Map<String, String> PASSWORDS = Map.of(
        "tiruwork", "NibAdmin2026!",
        "admin", "NibAdmin2026!",
        "emeliya", "NibOperator2026!",
        "hilwa", "NibAuditor2026!",
        "taye", "NibSupport2026!"
    );

    private static final Map<String, String> TOKEN_CACHE = new ConcurrentHashMap<>();

    @Autowired protected MockMvc mvc;
    @Autowired protected ObjectMapper mapper;
    @Autowired protected LogIngestionService ingestion;
    @Autowired protected LogEntryRepository logRepo;
    @Autowired protected TransactionTraceRepository traceRepo;
    @Autowired protected TransactionHopRepository hopRepo;
    @Autowired protected AlertEventRepository alertRepo;
    @Autowired protected PiiAuditLogRepository piiAuditRepo;
    @Autowired protected IncidentRepository incidentRepo;
    @Autowired protected UserRepository userRepo;

    @Autowired protected org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired protected com.nibbank.monitor.security.LoginAttemptService loginAttempts;
    @Autowired protected org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    @Autowired protected RoleRepository roleRepo;

    @BeforeEach
    void wipeTelemetry() {
        // Uploads from a previous test may still be finishing on the ingestion worker
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(20)).until(() ->
            jdbc.queryForObject("SELECT COUNT(*) FROM ingestion_jobs WHERE source = 'UPLOAD' AND status IN ('QUEUED','RUNNING')", Integer.class) == 0);
        jdbc.update("DELETE FROM ingestion_jobs");
        incidentRepo.deleteAllInBatch();
        // The PII audit repository is append-only by design; tests clear it with SQL (no triggers on H2).
        jdbc.update("DELETE FROM pii_audit_logs");
        alertRepo.deleteAllInBatch();
        hopRepo.deleteAllInBatch();
        traceRepo.deleteAllInBatch();
        logRepo.deleteAllInBatch();
    }

    // ---------- auth helpers ----------

    protected String token(String username) {
        return TOKEN_CACHE.computeIfAbsent(username, u -> login(u, PASSWORDS.get(u)));
    }

    protected String login(String username, String password) {
        try {
            MvcResult res = mvc.perform(post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(Map.of("username", username, "password", password))))
                .andReturn();
            if (res.getResponse().getStatus() != 200) {
                throw new IllegalStateException("login failed for " + username + ": HTTP " + res.getResponse().getStatus());
            }
            return mapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    protected static RequestPostProcessor bearer(String token) {
        return req -> {
            req.addHeader("Authorization", "Bearer " + token);
            return req;
        };
    }

    protected RequestPostProcessor as(String username) {
        return bearer(token(username));
    }

    /** Creates an active account that does not need a password change (direct DB insert, bypassing the API). */
    protected com.nibbank.monitor.entity.User createActiveUser(String username, String password, String... roles) {
        com.nibbank.monitor.entity.User u = new com.nibbank.monitor.entity.User(username, passwordEncoder.encode(password),
            "QA " + username, username + "@nibbank.et", "QA");
        for (String r : roles) {
            u.addRole(roleRepo.findByName(r).orElseThrow());
        }
        return userRepo.save(u);
    }

    protected static String uniqueName(String prefix) {
        return prefix + "_" + Long.toString(System.nanoTime(), 36);
    }

    // ---------- request helpers ----------

    /** Executes a request and returns the HTTP status; an unhandled server exception counts as 500. */
    protected int statusOf(MockHttpServletRequestBuilder request) throws Exception {
        try {
            return mvc.perform(request).andReturn().getResponse().getStatus();
        } catch (ServletException e) {
            return 500;
        }
    }

    protected JsonNode body(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    protected String json(Object o) throws Exception {
        return mapper.writeValueAsString(o);
    }

    // ---------- data helpers ----------

    protected LogEntry ingest(String line, String format, String server, boolean online) {
        return ingestion.ingestLogLine(line, format, server, online);
    }

    protected LogEntry ingestPipe(String line, boolean online) {
        return ingest(line, "PIPE_DELIMITED", "nib-superapp-srv01", online);
    }

    /** Polls an ingestion job until it reaches a terminal status and returns its JSON view. */
    protected JsonNode awaitJob(long jobId, String username) {
        JsonNode[] last = new JsonNode[1];
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(30))
            .pollInterval(java.time.Duration.ofMillis(50))
            .until(() -> {
                last[0] = body(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .get("/api/ingestion/jobs/" + jobId).with(as(username))).andReturn());
                String status = last[0].path("status").asText();
                return java.util.Set.of("COMPLETED", "FAILED", "REJECTED", "DUPLICATE").contains(status);
            });
        return last[0];
    }

    /** Uploads a file (expects 202) and waits for its job to finish. */
    protected JsonNode uploadAndWait(org.springframework.mock.web.MockMultipartFile file, String serverName, String username) throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/logs/upload").file(file);
        if (serverName != null) {
            request.param("serverName", serverName);
        }
        MvcResult res = mvc.perform(request.with(as(username))).andReturn();
        if (res.getResponse().getStatus() != 202) {
            throw new AssertionError("upload not accepted: HTTP " + res.getResponse().getStatus() + " " + res.getResponse().getContentAsString());
        }
        return awaitJob(body(res).get("jobId").asLong(), username);
    }
}
