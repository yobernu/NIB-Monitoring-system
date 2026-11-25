package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * NFR-1.3 RBAC on the endpoints behind the "Done" features, using real JWTs from /api/auth/login.
 * Expectations come from RAD §2 personas and the §7.1 traceability matrix.
 *
 *   ROLE_ADMIN    : everything
 *   ROLE_OPERATOR : LOGS_VIEW, LOGS_EXPORT, SERVERS_MANAGE, ALERTS_MANAGE, CHAT_ACCESS
 *   ROLE_AUDITOR  : LOGS_VIEW, PII_DECRYPT
 *   ROLE_SUPPORT  : LOGS_VIEW, CHAT_ACCESS
 */
class SecurityAuthorizationTest extends AbstractIntegrationTest {

    private static final MockMultipartFile LOG_FILE = new MockMultipartFile("file", "superapp.log", "text/plain",
        "2026-10-01 10:00:00 | INFO | nib-superapp-srv01 | Svc | heartbeat".getBytes());

    private Long alertId;

    @BeforeEach
    void seedAlert() {
        ingestPipe("2026-10-01 10:00:00 | ERROR | nib-superapp-srv01 | Svc | boom", true);
        alertId = alertRepo.findAll().get(0).getId();
    }

    // ---------------------------------------------------------------- anonymous

    static Stream<Arguments> protectedEndpoints() {
        Map<String, Supplier<MockHttpServletRequestBuilder>> m = new java.util.LinkedHashMap<>();
        m.put("GET /api/logs", () -> get("/api/logs"));
        m.put("GET /api/logs/stats", () -> get("/api/logs/stats"));
        m.put("POST /api/logs/simulate", () -> post("/api/logs/simulate"));
        m.put("POST /api/logs/upload", () -> multipart("/api/logs/upload").file(LOG_FILE));
        m.put("GET /api/transactions", () -> get("/api/transactions"));
        m.put("GET /api/transactions/stats", () -> get("/api/transactions/stats"));
        m.put("GET /api/alerts", () -> get("/api/alerts"));
        m.put("GET /api/servers", () -> get("/api/servers"));
        m.put("GET /api/users", () -> get("/api/users"));
        // Side-effect free probes: an open endpoint answers 400/404 instead of 401/403
        m.put("POST /api/users", () -> post("/api/users").contentType(MediaType.APPLICATION_JSON).content("{}"));
        m.put("PUT /api/users/{id}/roles", () -> put("/api/users/999999/roles").contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ROLE_ADMIN\"]}"));
        m.put("PUT /api/users/{id}/status", () -> put("/api/users/999999/status"));
        return m.entrySet().stream().map(e -> Arguments.of(e.getKey(), e.getValue()));
    }

    @ParameterizedTest(name = "anonymous {0} -> 401/403")
    @MethodSource("protectedEndpoints")
    void anonymousIsRejected(String name, Supplier<MockHttpServletRequestBuilder> request) throws Exception {
        int s = statusOf(request.get());
        assertTrue(s == 401 || s == 403, name + " is reachable without a token (HTTP " + s + ")");
    }

    @Test
    void anonymousCannotAcknowledgeAlert() throws Exception {
        int s = statusOf(post("/api/alerts/" + alertId + "/acknowledge"));
        assertTrue(s == 401 || s == 403, "HTTP " + s);
        assertFalse(alertRepo.findById(alertId).orElseThrow().getAcknowledged());
    }

    @Test
    void invalidTokenIsTreatedAsAnonymous() throws Exception {
        int s = statusOf(get("/api/logs").with(bearer("eyJhbGciOiJub25lIn0.eyJzdWIiOiJ0aXJ1d29yayJ9.")));
        assertTrue(s == 401 || s == 403, "HTTP " + s);
    }

    // ---------------------------------------------------------------- positive access

    @Test
    void everyPersonaCanViewLogsAndTransactions() throws Exception {
        for (String u : new String[]{"tiruwork", "emeliya", "hilwa", "taye"}) {
            assertEquals(200, statusOf(get("/api/logs").with(as(u))), u + " /api/logs");
            assertEquals(200, statusOf(get("/api/transactions").with(as(u))), u + " /api/transactions");
        }
    }

    @Test
    void operatorCanUploadAndAcknowledge() throws Exception {
        assertEquals(202, statusOf(multipart("/api/logs/upload").file(LOG_FILE).param("serverName", "nib-superapp-srv01").with(as("emeliya"))));
        assertEquals(200, statusOf(post("/api/alerts/" + alertId + "/acknowledge").with(as("emeliya"))));
    }

    // ---------------------------------------------------------------- least privilege

    @Test
    @DisplayName("SUPPORT (LOGS_VIEW, CHAT_ACCESS) cannot manage users")
    void supportCannotCreateUsers() throws Exception {
        int s = statusOf(post("/api/users").with(as("taye")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"rogue_admin\",\"password\":\"x\",\"fullName\":\"R\",\"email\":\"rogue@x.et\",\"roles\":[\"ROLE_ADMIN\"]}"));
        assertEquals(403, s);
        assertTrue(userRepo.findByUsername("rogue_admin").isEmpty(), "support user created an ADMIN account");
    }

    @Test
    @DisplayName("Privilege escalation: SUPPORT cannot grant itself ROLE_ADMIN")
    void supportCannotEscalateOwnRole() throws Exception {
        Long tayeId = userRepo.findByUsername("taye").orElseThrow().getId();
        int s = statusOf(put("/api/users/" + tayeId + "/roles").with(as("taye"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ROLE_ADMIN\"]}"));
        try {
            assertEquals(403, s);
        } finally {
            // restore seed data for other tests if the escalation succeeded
            if (s == 200) {
                mvc.perform(put("/api/users/" + tayeId + "/roles").with(as("tiruwork"))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ROLE_SUPPORT\"]}"));
            }
        }
    }

    @Test
    @DisplayName("OPERATOR cannot disable the administrator account")
    void operatorCannotDisableAdmin() throws Exception {
        Long adminId = userRepo.findByUsername("tiruwork").orElseThrow().getId();
        int s = statusOf(put("/api/users/" + adminId + "/status").with(as("emeliya"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"));
        try {
            assertEquals(403, s);
        } finally {
            if (s == 200) {
                mvc.perform(put("/api/users/" + adminId + "/status").with(as("tiruwork"))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"));
            }
        }
    }

    @Test
    @DisplayName("SUPPORT and AUDITOR (no SERVERS_MANAGE) cannot upload logs")
    void nonOperatorsCannotUpload() throws Exception {
        assertEquals(403, statusOf(multipart("/api/logs/upload").file(LOG_FILE).with(as("taye"))), "support");
        assertEquals(403, statusOf(multipart("/api/logs/upload").file(LOG_FILE).with(as("hilwa"))), "auditor");
    }

    @Test
    @DisplayName("SUPPORT and AUDITOR (no ALERTS_MANAGE) cannot acknowledge alerts")
    void nonOperatorsCannotAcknowledge() throws Exception {
        assertEquals(403, statusOf(post("/api/alerts/" + alertId + "/acknowledge").with(as("taye"))), "support");
        assertEquals(403, statusOf(post("/api/alerts/" + alertId + "/acknowledge").with(as("hilwa"))), "auditor");
        AlertEvent a = alertRepo.findById(alertId).orElseThrow();
        assertFalse(a.getAcknowledged());
    }

    @Test
    @DisplayName("Non-admins cannot list the staff directory")
    void nonAdminsCannotListUsers() throws Exception {
        assertEquals(403, statusOf(get("/api/users").with(as("taye"))));
    }

    // ---------------------------------------------------------------- token lifecycle

    @Test
    @DisplayName("A disabled account's already-issued JWT stops working")
    void disabledUsersTokenIsRevoked() throws Exception {
        String name = uniqueName("qa_disable_me");
        Long id = createActiveUser(name, "Str0ng!Passw0rd", "ROLE_OPERATOR").getId();
        String token = login(name, "Str0ng!Passw0rd");
        assertEquals(200, statusOf(get("/api/logs").with(bearer(token))), "precondition: token works while enabled");

        mvc.perform(put("/api/users/" + id + "/status").with(as("tiruwork"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"));

        int s = statusOf(get("/api/logs").with(bearer(token)));
        assertTrue(s == 401 || s == 403, "disabled user's token still accepted (HTTP " + s + ")");
    }

    // ---------------------------------------------------------------- CORS

    @Test
    void corsAllowsDevOriginOnly() throws Exception {
        MvcResult ok = mvc.perform(options("/api/logs")
            .header(HttpHeaders.ORIGIN, "http://localhost:5173")
            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")).andReturn();
        assertEquals("http://localhost:5173", ok.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));

        MvcResult evil = mvc.perform(options("/api/logs")
            .header(HttpHeaders.ORIGIN, "https://evil.example.com")
            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")).andReturn();
        assertNull(evil.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        assertEquals(403, evil.getResponse().getStatus());
    }
}
