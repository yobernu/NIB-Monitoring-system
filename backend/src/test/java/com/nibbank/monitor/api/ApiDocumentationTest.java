package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** With the uat profile the API documentation is published — accurately, outside /api, under the strict CSP. */
@ActiveProfiles({"test", "uat"})
class ApiDocumentationTest extends AbstractIntegrationTest {

    @Test
    @DisplayName("OpenAPI description: build version, no hardcoded servers or internal addresses, bearer auth")
    void openApiDescriptionIsAccurate() throws Exception {
        var res = mvc.perform(get("/v3/api-docs")).andReturn().getResponse();
        assertEquals(200, res.getStatus());
        String raw = res.getContentAsString();
        JsonNode doc = mapper.readTree(raw);
        assertEquals("NiB Monitor API", doc.get("info").get("title").asText());
        assertEquals("1.0.0", doc.get("info").get("version").asText(), "version comes from the build");
        assertFalse(raw.contains("PROD"), "no production claims");
        assertFalse(raw.matches("(?s).*10\\.10\\.\\d+\\.\\d+.*"), "no internal node addresses");
        assertFalse(raw.contains(":5174") || raw.contains("localhost:8080"), "servers are derived from the request");
        assertEquals("bearer", doc.get("components").get("securitySchemes").get("bearerAuth").get("scheme").asText());
        assertTrue(doc.get("paths").has("/api/logs"));
        JsonNode login = doc.get("paths").get("/api/auth/login").get("post");
        assertTrue(login.has("security") && login.get("security").isEmpty(), "login is documented as public");
        assertTrue(doc.get("paths").fieldNames().hasNext());
        doc.get("paths").fieldNames().forEachRemaining(p ->
            assertFalse(p.startsWith("/docs") || p.startsWith("/v3"), "documentation endpoints are not part of the API: " + p));
    }

    @Test
    @DisplayName("Swagger UI lives at /docs, outside /api, under the application's strict CSP")
    void swaggerUiOutsideApiWithStrictCsp() throws Exception {
        var redirect = mvc.perform(get("/docs")).andReturn().getResponse();
        assertEquals(302, redirect.getStatus());
        assertTrue(redirect.getRedirectedUrl().contains("/swagger-ui/index.html"), redirect.getRedirectedUrl());

        var ui = mvc.perform(get("/swagger-ui/index.html")).andReturn().getResponse();
        assertEquals(200, ui.getStatus());
        String csp = ui.getHeader("Content-Security-Policy");
        assertTrue(csp.contains("script-src 'self';"), csp);
        assertFalse(csp.contains("script-src 'self' 'unsafe-inline'"), csp);
        assertFalse(ui.getContentAsString().contains("<script>"), "Swagger UI page must not need inline scripts");
    }
}
