package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Security headers, uniform error bodies, and route-level access rules. */
class HttpHardeningTest extends AbstractIntegrationTest {

    @Test
    @DisplayName("Security headers on API and static responses")
    void securityHeaders() throws Exception {
        for (MvcResult r : new MvcResult[]{
            mvc.perform(get("/api/logs/stats").with(as("taye"))).andReturn(),
            mvc.perform(get("/index.html")).andReturn()}) {
            var res = r.getResponse();
            assertNotNull(res.getHeader("Content-Security-Policy"));
            assertTrue(res.getHeader("Content-Security-Policy").contains("frame-ancestors 'none'"));
            String scriptSrc = java.util.Arrays.stream(res.getHeader("Content-Security-Policy").split(";"))
                .map(String::trim).filter(d -> d.startsWith("script-src")).findFirst().orElseThrow();
            assertEquals("script-src 'self'", scriptSrc, "scripts from the same origin only, never inline");
            assertFalse(res.getHeader("Content-Security-Policy").contains("https:"), "no wildcard https: origins");
            assertEquals("DENY", res.getHeader("X-Frame-Options"));
            assertEquals("nosniff", res.getHeader("X-Content-Type-Options"));
            assertEquals("no-referrer", res.getHeader("Referrer-Policy"));
            assertNotNull(res.getHeader("Permissions-Policy"));
            assertTrue(String.valueOf(res.getHeader("Cache-Control")).contains("no-store") || r.getRequest().getRequestURI().endsWith(".html"));
        }
    }

    @Test
    @DisplayName("401 body is JSON with code UNAUTHENTICATED (not an HTML error page)")
    void unauthenticatedBody() throws Exception {
        MvcResult r = mvc.perform(get("/api/logs")).andReturn();
        assertEquals(401, r.getResponse().getStatus());
        JsonNode b = body(r);
        assertEquals("UNAUTHENTICATED", b.get("code").asText());
        assertEquals("/api/logs", b.get("path").asText());
    }

    @Test
    @DisplayName("403 body is JSON with code FORBIDDEN")
    void forbiddenBody() throws Exception {
        MvcResult r = mvc.perform(get("/api/users").with(as("taye"))).andReturn();
        assertEquals(403, r.getResponse().getStatus());
        assertEquals("FORBIDDEN", body(r).get("code").asText());
    }

    @Test
    void unknownApiRouteIs404Json() throws Exception {
        MvcResult r = mvc.perform(get("/api/does-not-exist").with(as("taye"))).andReturn();
        assertEquals(404, r.getResponse().getStatus());
        assertEquals("NOT_FOUND", body(r).get("code").asText());
    }

    @Test
    @DisplayName("Paging is bounded: size > 100 is rejected on every list endpoint")
    void pageSizeIsCapped() throws Exception {
        assertEquals(400, statusOf(get("/api/logs?size=101").with(as("emeliya"))));
        assertEquals(400, statusOf(get("/api/transactions?size=5000").with(as("emeliya"))));
        assertEquals(400, statusOf(get("/api/alerts?size=1000").with(as("emeliya"))));
        assertEquals(400, statusOf(get("/api/incidents?size=1000").with(as("emeliya"))));
        assertEquals(200, statusOf(get("/api/logs?size=100").with(as("emeliya"))));
    }

    @Test
    @DisplayName("Node endpoints answer errors with the uniform JSON body (no empty 400/404)")
    void nodeErrorsAreUniformJson() throws Exception {
        var missing = mvc.perform(get("/api/servers/no-such-node").with(as("emeliya"))).andReturn().getResponse();
        assertEquals(404, missing.getStatus());
        assertEquals("NOT_FOUND", mapper.readTree(missing.getContentAsString()).get("code").asText());
        assertEquals(404, statusOf(get("/api/servers/no-such-node/stats").with(as("emeliya"))));
        var badStatus = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/servers/nib-t24-core01/status")
            .with(as("emeliya")).contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"status\":\"BROKEN\"}")).andReturn().getResponse();
        assertEquals(400, badStatus.getStatus());
        assertTrue(mapper.readTree(badStatus.getContentAsString()).get("message").asText().contains("ONLINE, DEGRADED, OFFLINE"));
    }

    @Test
    void overlongSearchIsRejected() throws Exception {
        assertEquals(400, statusOf(get("/api/logs").param("search", "a".repeat(201)).with(as("emeliya"))));
    }

    @Test
    @DisplayName("LIKE wildcards in search are literals, not match-everything patterns")
    void likeWildcardsAreEscaped() throws Exception {
        ingestPipe("2026-10-01 10:00:00 | INFO | nib-superapp-srv01 | Svc | plain message", true);
        JsonNode pct = body(mvc.perform(get("/api/logs").param("search", "%").with(as("emeliya"))).andReturn());
        assertEquals(0, pct.get("totalItems").asInt());
        JsonNode underscore = body(mvc.perform(get("/api/logs").param("search", "_").with(as("emeliya"))).andReturn());
        assertEquals(0, underscore.get("totalItems").asInt());
    }

    @Test
    @DisplayName("Non-GET requests outside /api are denied; the SPA shell is public")
    void routeRules() throws Exception {
        assertEquals(200, statusOf(get("/")));
        int s = statusOf(post("/some-static-path"));
        assertTrue(s == 401 || s == 403, "HTTP " + s);
    }

    @Test
    @DisplayName("Upload rejects non-log file types")
    void uploadRejectsOtherFileTypes() throws Exception {
        var exe = new org.springframework.mock.web.MockMultipartFile("file", "payload.exe", "application/octet-stream", new byte[]{1, 2, 3});
        assertEquals(400, statusOf(multipart("/api/logs/upload").file(exe).param("serverName", "nib-superapp-srv01").with(as("emeliya"))));
        var html = new org.springframework.mock.web.MockMultipartFile("file", "x.html", "text/html", "<script>".getBytes());
        assertEquals(400, statusOf(multipart("/api/logs/upload").file(html).param("serverName", "nib-superapp-srv01").with(as("emeliya"))));
    }
}
