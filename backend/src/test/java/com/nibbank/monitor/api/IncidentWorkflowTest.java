package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** FR-6.4 incident workflow: escalation, lifecycle, assignment, notes, filters and RBAC. */
class IncidentWorkflowTest extends AbstractIntegrationTest {

    private Long alertId;

    @BeforeEach
    void seedAlert() {
        ingestPipe("2026-10-01 10:00:00 | ERROR | nib-superapp-srv01 | PaymentService | TX-INC-1 | +251911223344 | 700012345678 | 10.00 | Payment to 700098765432 failed", true);
        alertId = alertRepo.findAll().get(0).getId();
    }

    private MvcResult call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, String user, Object body) throws Exception {
        if (body != null) {
            req = req.contentType(MediaType.APPLICATION_JSON).content(json(body));
        }
        return mvc.perform(req.with(as(user))).andReturn();
    }

    private JsonNode create(Map<String, Object> body) throws Exception {
        MvcResult r = call(post("/api/incidents"), "emeliya", body);
        assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return body(r);
    }

    private Map<String, Object> incident(String summary) {
        Map<String, Object> m = new HashMap<>();
        m.put("serverName", "nib-superapp-srv01");
        m.put("summary", summary);
        m.put("severity", "HIGH");
        return m;
    }

    private int setStatus(long id, String status) throws Exception {
        return call(put("/api/incidents/" + id + "/status"), "emeliya", Map.of("status", status)).getResponse().getStatus();
    }

    @Test
    @DisplayName("Escalating an alert links it both ways, acknowledges it, and cannot be repeated (409)")
    void escalationIsOnce() throws Exception {
        Map<String, Object> body = incident("Payment gateway failing");
        body.put("alertId", alertId);
        body.put("transactionId", "TX-INC-1");
        JsonNode inc = create(body);
        assertEquals("OPEN", inc.get("status").asText());
        assertEquals("emeliya", inc.get("assignedTo").asText(), "creator owns the incident by default");

        AlertEvent alert = alertRepo.findById(alertId).orElseThrow();
        assertEquals(inc.get("id").asLong(), alert.getIncidentId());
        assertTrue(alert.getAcknowledged());

        JsonNode alertView = body(call(get("/api/alerts"), "emeliya", null)).get("alerts").get(0);
        assertEquals(inc.get("id").asLong(), alertView.get("incidentId").asLong());

        MvcResult again = call(post("/api/incidents"), "emeliya", body);
        assertEquals(409, again.getResponse().getStatus());
        assertTrue(body(again).get("message").asText().contains("already escalated"));
    }

    @Test
    @DisplayName("Lifecycle: OPEN -> INVESTIGATING -> RESOLVED -> reopen -> RESOLVED -> CLOSED (terminal)")
    void statusLifecycle() throws Exception {
        long id = create(incident("Latency spike")).get("id").asLong();
        assertEquals(200, setStatus(id, "investigating"));
        assertEquals(200, setStatus(id, "RESOLVED"));
        JsonNode resolved = body(call(get("/api/incidents/" + id), "emeliya", null)).get("incident");
        assertEquals("emeliya", resolved.get("resolvedBy").asText());
        assertFalse(resolved.get("resolvedAt").isNull());

        assertEquals(200, setStatus(id, "OPEN"));
        JsonNode reopened = body(call(get("/api/incidents/" + id), "emeliya", null)).get("incident");
        assertTrue(reopened.get("resolvedBy").isNull(), "reopen clears the resolution");

        assertEquals(200, setStatus(id, "RESOLVED"));
        assertEquals(200, setStatus(id, "CLOSED"));
        assertEquals(409, setStatus(id, "OPEN"), "closed incidents are terminal");
        assertEquals(409, call(post("/api/incidents/" + id + "/notes"), "emeliya", Map.of("note", "late note")).getResponse().getStatus());
        assertEquals(409, call(put("/api/incidents/" + id + "/assign"), "emeliya", Map.of("assignedTo", "tiruwork")).getResponse().getStatus());
    }

    @Test
    @DisplayName("SDD §4: illegal transitions and same-state updates are rejected with 409; legal ones work")
    void transitionTableIsEnforced() throws Exception {
        long id = create(incident("transitions")).get("id").asLong();
        assertEquals(409, setStatus(id, "CLOSED"), "OPEN -> CLOSED skips resolution");
        assertEquals(409, setStatus(id, "OPEN"), "same state");
        assertEquals(200, setStatus(id, "INVESTIGATING"));
        assertEquals(409, setStatus(id, "CLOSED"), "INVESTIGATING -> CLOSED skips resolution");
        assertEquals(200, setStatus(id, "OPEN"), "back to the queue");
        assertEquals(200, setStatus(id, "RESOLVED"), "quick fix straight from OPEN");
        assertEquals(409, setStatus(id, "INVESTIGATING"), "a resolved incident is reopened, not re-investigated");
        assertEquals(409, setStatus(id, "RESOLVED"), "same state");
        assertEquals(200, setStatus(id, "CLOSED"));
        for (String s : new String[] {"OPEN", "INVESTIGATING", "RESOLVED", "CLOSED"}) {
            assertEquals(409, setStatus(id, s), "CLOSED is terminal: " + s);
        }
    }

    @Test
    void invalidStatusAndMissingFieldsAre400() throws Exception {
        long id = create(incident("x")).get("id").asLong();
        assertEquals(400, setStatus(id, "DONE"));
        assertEquals(400, call(put("/api/incidents/" + id + "/status"), "emeliya", Map.of()).getResponse().getStatus());
        assertEquals(400, call(post("/api/incidents"), "emeliya", Map.of("summary", "no server")).getResponse().getStatus());
        assertEquals(400, call(post("/api/incidents"), "emeliya", Map.of("serverName", "nib-superapp-srv01")).getResponse().getStatus());
        Map<String, Object> badSev = incident("y");
        badSev.put("severity", "URGENT");
        assertEquals(400, call(post("/api/incidents"), "emeliya", badSev).getResponse().getStatus());
        assertEquals(404, setStatus(999_999, "OPEN"));
    }

    @Test
    @DisplayName("Assignment: only active users with ALERTS_MANAGE; null unassigns")
    void assignment() throws Exception {
        long id = create(incident("assign me")).get("id").asLong();
        JsonNode assignees = body(call(get("/api/incidents/assignees"), "emeliya", null));
        Set<String> names = new HashSet<>();
        assignees.forEach(a -> names.add(a.get("username").asText()));
        assertTrue(names.containsAll(Set.of("emeliya", "tiruwork", "admin")));
        assertFalse(names.contains("taye"), "support cannot own incidents");
        assertFalse(names.contains("hilwa"), "auditor cannot own incidents");

        assertEquals("tiruwork", body(call(put("/api/incidents/" + id + "/assign"), "emeliya", Map.of("assignedTo", "tiruwork"))).get("assignedTo").asText());
        assertEquals(400, call(put("/api/incidents/" + id + "/assign"), "emeliya", Map.of("assignedTo", "taye")).getResponse().getStatus());
        assertEquals(400, call(put("/api/incidents/" + id + "/assign"), "emeliya", Map.of("assignedTo", "ghost")).getResponse().getStatus());
        Map<String, Object> unassign = new HashMap<>();
        unassign.put("assignedTo", null);
        assertTrue(body(call(put("/api/incidents/" + id + "/assign"), "emeliya", unassign)).get("assignedTo").isNull());
    }

    @Test
    @DisplayName("Notes are appended with author and time, validated, and single-line")
    void notes() throws Exception {
        long id = create(incident("noted")).get("id").asLong();
        call(post("/api/incidents/" + id + "/notes"), "emeliya", Map.of("note", "Checked ESB queue\nall clear"));
        JsonNode inc = body(call(post("/api/incidents/" + id + "/notes"), "tiruwork", Map.of("note", "Escalated to vendor")));
        String notes = inc.get("investigationNotes").asText();
        String[] lines = notes.split("\n");
        assertEquals(2, lines.length);
        assertTrue(lines[0].matches("\\[\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2} - emeliya] Checked ESB queue all clear"), lines[0]);
        assertTrue(lines[1].contains("- tiruwork] Escalated to vendor"));

        assertEquals(400, call(post("/api/incidents/" + id + "/notes"), "emeliya", Map.of("note", "  ")).getResponse().getStatus());
        assertEquals(400, call(post("/api/incidents/" + id + "/notes"), "emeliya", Map.of("note", "x".repeat(2001))).getResponse().getStatus());
    }

    @Test
    @DisplayName("List envelope, filters, summary and PII masking")
    void listFiltersAndMasking() throws Exception {
        create(incident("Gateway timeout for account 700012345678"));
        long critical = create(Map.of("serverName", "nib-wso2-esb01", "summary", "ESB down", "severity", "CRITICAL", "title", "ESB outage")).get("id").asLong();
        setStatus(critical, "INVESTIGATING");

        JsonNode all = body(call(get("/api/incidents"), "emeliya", null));
        assertEquals(2, all.get("totalItems").asInt());
        assertFalse(all.toString().contains("700012345678"), "summary must be masked");

        assertEquals(1, body(call(get("/api/incidents?status=INVESTIGATING"), "emeliya", null)).get("totalItems").asInt());
        assertEquals(1, body(call(get("/api/incidents?severity=CRITICAL"), "emeliya", null)).get("totalItems").asInt());
        assertEquals(1, body(call(get("/api/incidents?server=nib-wso2-esb01"), "emeliya", null)).get("totalItems").asInt());
        assertEquals(1, body(call(get("/api/incidents").param("search", "outage"), "emeliya", null)).get("totalItems").asInt());
        assertEquals(400, call(get("/api/incidents?status=WHATEVER"), "emeliya", null).getResponse().getStatus());

        JsonNode summary = body(call(get("/api/incidents/summary"), "emeliya", null));
        assertTrue(summary.get("investigating").asInt() >= 1);
        assertTrue(summary.get("critical").asInt() >= 1);
    }

    @Test
    void incidentsRequireAlertsManage() throws Exception {
        assertEquals(403, call(get("/api/incidents"), "taye", null).getResponse().getStatus());
        assertEquals(403, call(get("/api/incidents/assignees"), "hilwa", null).getResponse().getStatus());
        assertEquals(403, call(post("/api/incidents"), "hilwa", incident("nope")).getResponse().getStatus());
    }
}
