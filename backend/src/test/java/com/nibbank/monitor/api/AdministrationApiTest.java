package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.Role;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Phase 2 administration: server nodes + metrics, user profile / soft delete, role edit / delete. */
class AdministrationApiTest extends AbstractIntegrationTest {

    private MvcResult call(MockHttpServletRequestBuilder req, String user, Object body) throws Exception {
        if (body != null) {
            req = req.contentType(MediaType.APPLICATION_JSON).content(json(body));
        }
        return mvc.perform(req.with(as(user))).andReturn();
    }

    private Map<String, Object> node(String name) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", name);
        m.put("displayName", "QA node " + name);
        m.put("ipAddress", "10.10.50.7");
        m.put("environment", "UAT");
        m.put("serverType", "OTHER");
        m.put("logFormat", "STANDARD");
        return m;
    }

    // ------------------------------------------------------------------ servers

    @Test
    @DisplayName("Admin creates, edits and deletes a node; duplicates and invalid input are rejected")
    void serverLifecycle() throws Exception {
        String name = "qa-node-" + Long.toString(System.nanoTime(), 36);
        MvcResult created = call(post("/api/servers"), "tiruwork", node(name));
        assertEquals(201, created.getResponse().getStatus(), created.getResponse().getContentAsString());
        assertEquals("ONLINE", body(created).get("status").asText());
        assertEquals(409, call(post("/api/servers"), "tiruwork", node(name)).getResponse().getStatus());

        Map<String, Object> edit = node(name);
        edit.put("displayName", "Renamed");
        edit.put("ipAddress", "core-db.nibbank.local");
        JsonNode updated = body(call(put("/api/servers/" + name), "tiruwork", edit));
        assertEquals("Renamed", updated.get("displayName").asText());
        assertEquals("core-db.nibbank.local", updated.get("ipAddress").asText());
        assertEquals(name, updated.get("name").asText(), "name is immutable");

        assertEquals(204, call(delete("/api/servers/" + name), "tiruwork", null).getResponse().getStatus());
        assertEquals(404, call(get("/api/servers/" + name), "tiruwork", null).getResponse().getStatus());
    }

    @Test
    @DisplayName("Ingestion profile: stored, validated (zone, globs, level, ranges) and replaced on PUT")
    void ingestionProfile() throws Exception {
        String name = "qa-prof-" + Long.toString(System.nanoTime(), 36);
        Map<String, Object> body = node(name);
        body.put("pipelineOrder", 5);
        body.put("terminalHop", true);
        body.put("channel", "TELEBIRR");
        body.put("fileNamePatterns", "Telebirr-*.log, tb_??.txt");
        body.put("timeZone", "Africa/Addis_Ababa");
        body.put("minLevel", "info");
        body.put("expectedIntervalMinutes", 30);
        JsonNode created = body(call(post("/api/servers"), "tiruwork", body));
        assertEquals(5, created.get("pipelineOrder").asInt());
        assertTrue(created.get("terminalHop").asBoolean());
        assertEquals("telebirr-*.log,tb_??.txt", created.get("fileNamePatterns").asText(), "normalised, lower case");
        assertEquals("INFO", created.get("minLevel").asText());
        assertEquals("MANUAL", created.get("statusSource").asText());

        for (Map.Entry<String, Object> bad : List.of(Map.<String, Object>entry("timeZone", "Mars/Olympus"),
                Map.<String, Object>entry("fileNamePatterns", "../etc/*.log"), Map.<String, Object>entry("fileNamePatterns", "**.log"),
                Map.<String, Object>entry("fileNamePatterns", "a,b,c,d,e,f"), Map.<String, Object>entry("minLevel", "DEBUG"),
                Map.<String, Object>entry("pipelineOrder", 0), Map.<String, Object>entry("expectedIntervalMinutes", 20000),
                Map.<String, Object>entry("channel", "bad channel"))) {
            Map<String, Object> invalid = node(name);
            invalid.put(bad.getKey(), bad.getValue());
            assertEquals(400, call(put("/api/servers/" + name), "tiruwork", invalid).getResponse().getStatus(), bad.toString());
        }

        JsonNode cleared = body(call(put("/api/servers/" + name), "tiruwork", node(name)));
        assertTrue(cleared.get("pipelineOrder").isNull(), "PUT replaces the profile");
        assertFalse(cleared.get("terminalHop").asBoolean());
        assertTrue(cleared.get("timeZone").isNull());
        call(delete("/api/servers/" + name), "tiruwork", null);
    }

    @Test
    @DisplayName("The RAD topology nodes are seeded with their ingestion profiles")
    void seededProfiles() throws Exception {
        JsonNode servers = body(call(get("/api/servers"), "emeliya", null));
        Map<String, JsonNode> byName = new HashMap<>();
        servers.forEach(n -> byName.put(n.get("name").asText(), n));
        assertEquals("*t24*", byName.get("nib-t24-core01").get("fileNamePatterns").asText());
        assertTrue(byName.get("nib-t24-core01").get("terminalHop").asBoolean());
        assertTrue(byName.get("nib-ethswitch-gw01").get("terminalHop").asBoolean());
        assertFalse(byName.get("nib-superapp-srv01").get("terminalHop").asBoolean());
        assertEquals("SUPERAPP", byName.get("nib-superapp-srv01").get("channel").asText());
        assertEquals(1, byName.get("nib-superapp-srv01").get("pipelineOrder").asInt());
        assertTrue(byName.get("nib-wso2-esb01").get("timeZone").isNull(), "zones are not invented");
    }

    @Test
    void serverValidation() throws Exception {
        Map<String, Object> badName = node("Bad Name!");
        assertEquals(400, call(post("/api/servers"), "tiruwork", badName).getResponse().getStatus());
        for (String ip : new String[]{"999.1.1.1", "10.0.0", "not a host!", "<script>"}) {
            Map<String, Object> m = node("qa-ip-" + Math.abs(ip.hashCode()));
            m.put("ipAddress", ip);
            assertEquals(400, call(post("/api/servers"), "tiruwork", m).getResponse().getStatus(), ip);
        }
        Map<String, Object> badEnum = node("qa-enum-node");
        badEnum.put("logFormat", "JSON");
        assertEquals(400, call(post("/api/servers"), "tiruwork", badEnum).getResponse().getStatus());
    }

    @Test
    @DisplayName("A node with stored logs cannot be deleted (409)")
    void deleteNodeWithLogsIs409() throws Exception {
        ingestPipe("2026-10-01 10:00:00 | INFO | nib-superapp-srv01 | Svc | hello", true);
        MvcResult r = call(delete("/api/servers/nib-superapp-srv01"), "tiruwork", null);
        assertEquals(409, r.getResponse().getStatus());
        assertTrue(body(r).get("message").asText().contains("log line"));
    }

    @Test
    void serverAdministrationIsAdminOnly() throws Exception {
        assertEquals(403, call(post("/api/servers"), "emeliya", node("qa-op-node")).getResponse().getStatus());
        assertEquals(403, call(put("/api/servers/nib-t24-core01"), "emeliya", node("nib-t24-core01")).getResponse().getStatus());
        assertEquals(403, call(delete("/api/servers/nib-t24-core01"), "emeliya", null).getResponse().getStatus());
    }

    @Test
    @DisplayName("Metrics push: SERVERS_MANAGE only, 0-100 validated, visible in the server list")
    void metricsPush() throws Exception {
        MvcResult r = call(put("/api/servers/nib-ethswitch-gw01/metrics"), "emeliya",
            Map.of("cpuPercent", 42.26, "memoryPercent", 71.0, "diskPercent", 93.5));
        assertEquals(200, r.getResponse().getStatus());
        JsonNode node = body(r);
        assertEquals(42.3, node.get("cpuPercent").asDouble());
        assertFalse(node.get("metricsUpdatedAt").isNull());

        JsonNode list = body(call(get("/api/servers"), "taye", null));
        boolean found = false;
        for (JsonNode n : list) {
            if (n.get("name").asText().equals("nib-ethswitch-gw01")) {
                assertEquals(93.5, n.get("diskPercent").asDouble());
                found = true;
            }
        }
        assertTrue(found);

        assertEquals(400, call(put("/api/servers/nib-ethswitch-gw01/metrics"), "emeliya", Map.of("cpuPercent", 120)).getResponse().getStatus());
        assertEquals(400, call(put("/api/servers/nib-ethswitch-gw01/metrics"), "emeliya", Map.of("cpuPercent", -1)).getResponse().getStatus());
        assertEquals(400, call(put("/api/servers/nib-ethswitch-gw01/metrics"), "emeliya", Map.of()).getResponse().getStatus());
        assertEquals(403, call(put("/api/servers/nib-ethswitch-gw01/metrics"), "taye", Map.of("cpuPercent", 1)).getResponse().getStatus());
        assertEquals(404, call(put("/api/servers/ghost-node/metrics"), "emeliya", Map.of("cpuPercent", 1)).getResponse().getStatus());
    }

    // ------------------------------------------------------------------ users

    @Test
    @DisplayName("Admin edits a staff profile; duplicate e-mail rejected")
    void editProfile() throws Exception {
        String name = uniqueName("qa_profile");
        Long id = createActiveUser(name, "Str0ng!Passw0rd", "ROLE_SUPPORT").getId();
        JsonNode updated = body(call(put("/api/users/" + id), "tiruwork",
            Map.of("fullName", "Renamed Person", "email", "Renamed." + name + "@NibBank.et", "department", "Card Ops")));
        assertEquals("Renamed Person", updated.get("fullName").asText());
        assertEquals(("renamed." + name + "@nibbank.et").toLowerCase(), updated.get("email").asText());
        assertEquals("Card Ops", updated.get("department").asText());

        assertEquals(400, call(put("/api/users/" + id), "tiruwork", Map.of("fullName", "X", "email", "tiruwork@nibbank.et")).getResponse().getStatus());
        assertEquals(400, call(put("/api/users/" + id), "tiruwork", Map.of("fullName", "", "email", "a@b.et")).getResponse().getStatus());
        assertEquals(403, call(put("/api/users/" + id), "emeliya", Map.of("fullName", "X", "email", "x@b.et")).getResponse().getStatus());
    }

    @Test
    @DisplayName("Soft delete: hidden, cannot sign in, tokens revoked, username never reused; self-delete blocked")
    void softDelete() throws Exception {
        String name = uniqueName("qa_delete");
        Long id = createActiveUser(name, "Str0ng!Passw0rd", "ROLE_SUPPORT").getId();
        String token = login(name, "Str0ng!Passw0rd");

        assertEquals(204, call(delete("/api/users/" + id), "tiruwork", null).getResponse().getStatus());
        String list = call(get("/api/users"), "tiruwork", null).getResponse().getContentAsString();
        assertFalse(list.contains("\"" + name + "\""), "deleted user still listed");
        assertEquals(404, call(get("/api/users/" + id), "tiruwork", null).getResponse().getStatus());
        assertThrows(IllegalStateException.class, () -> login(name, "Str0ng!Passw0rd"));
        assertEquals(401, statusOf(get("/api/logs").with(bearer(token))));

        Map<String, Object> reuse = Map.of("username", name, "password", "Str0ng!Passw0rd", "fullName", "Again",
            "email", name + "2@nibbank.et", "roles", List.of("ROLE_SUPPORT"));
        assertEquals(400, call(post("/api/users"), "tiruwork", reuse).getResponse().getStatus(), "username must never be reused");

        Long self = userRepo.findByUsername("tiruwork").orElseThrow().getId();
        assertEquals(400, call(delete("/api/users/" + self), "tiruwork", null).getResponse().getStatus());
        assertEquals(403, call(delete("/api/users/" + id), "emeliya", null).getResponse().getStatus());
    }

    // ------------------------------------------------------------------ roles

    private Long customRole(String name, String... permissions) throws Exception {
        MvcResult r = call(post("/api/roles"), "tiruwork", Map.of("name", name, "description", "QA", "permissions", List.of(permissions)));
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return body(r).get("id").asLong();
    }

    @Test
    @DisplayName("Role edit: permissions replaced; unknown permission rejected; ROLE_ADMIN permissions locked")
    void editRoles() throws Exception {
        Long id = customRole("QA_EDIT_" + System.nanoTime() % 100000, "LOGS_VIEW");
        JsonNode updated = body(call(put("/api/roles/" + id), "tiruwork",
            Map.of("description", "Reviewers", "permissions", List.of("LOGS_VIEW", "logs_export"))));
        assertEquals(List.of("LOGS_EXPORT", "LOGS_VIEW"), List.of(updated.get("permissions").get(0).asText(), updated.get("permissions").get(1).asText()));
        assertEquals("Reviewers", updated.get("description").asText());
        assertFalse(updated.get("builtIn").asBoolean());

        assertEquals(400, call(put("/api/roles/" + id), "tiruwork", Map.of("permissions", List.of("GOD_MODE"))).getResponse().getStatus());

        Role admin = roleRepo.findByName("ROLE_ADMIN").orElseThrow();
        assertEquals(400, call(put("/api/roles/" + admin.getId()), "tiruwork", Map.of("permissions", List.of("LOGS_VIEW"))).getResponse().getStatus());
        List<String> allPerms = admin.getPermissions().stream().map(p -> p.getName()).toList();
        assertEquals(200, call(put("/api/roles/" + admin.getId()), "tiruwork",
            Map.of("description", "Full Administrator with unrestricted access", "permissions", allPerms)).getResponse().getStatus(),
            "unchanged permission set is accepted");
        assertEquals(403, call(put("/api/roles/" + id), "emeliya", Map.of("permissions", List.of("LOGS_VIEW"))).getResponse().getStatus());
    }

    @Test
    @DisplayName("Role delete: built-ins protected (400), assigned roles blocked (409), unused custom role deleted")
    void deleteRoles() throws Exception {
        Role operator = roleRepo.findByName("ROLE_OPERATOR").orElseThrow();
        assertEquals(400, call(delete("/api/roles/" + operator.getId()), "tiruwork", null).getResponse().getStatus());

        String roleName = "QA_DEL_" + System.nanoTime() % 100000;
        Long id = customRole(roleName, "LOGS_VIEW");
        createActiveUser(uniqueName("qa_roleholder"), "Str0ng!Passw0rd", "ROLE_" + roleName);
        MvcResult blocked = call(delete("/api/roles/" + id), "tiruwork", null);
        assertEquals(409, blocked.getResponse().getStatus());

        Long unused = customRole("QA_FREE_" + System.nanoTime() % 100000, "LOGS_VIEW");
        assertEquals(204, call(delete("/api/roles/" + unused), "tiruwork", null).getResponse().getStatus());
        assertTrue(roleRepo.findById(unused).isEmpty());
        assertEquals(404, call(delete("/api/roles/999999"), "tiruwork", null).getResponse().getStatus());

        JsonNode roles = body(call(get("/api/roles"), "tiruwork", null));
        Set<String> builtIn = new java.util.HashSet<>();
        roles.forEach(r -> { if (r.get("builtIn").asBoolean()) builtIn.add(r.get("name").asText()); });
        assertEquals(Set.of("ROLE_ADMIN", "ROLE_OPERATOR", "ROLE_AUDITOR", "ROLE_SUPPORT"), builtIn);
    }
}
