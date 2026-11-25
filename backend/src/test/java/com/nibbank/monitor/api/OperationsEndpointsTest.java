package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Phase 4: actuator probes (minimal, public), admin-only health details, nothing else exposed. */
class OperationsEndpointsTest extends AbstractIntegrationTest {

    @Test
    @DisplayName("Health is public but reveals only UP/DOWN to anonymous callers")
    void healthIsPublicAndMinimal() throws Exception {
        JsonNode anonymous = body(mvc.perform(get("/actuator/health")).andReturn());
        assertEquals("UP", anonymous.get("status").asText());
        assertNull(anonymous.get("components"), "component details must not be public: " + anonymous);

        JsonNode operator = body(mvc.perform(get("/actuator/health").with(as("emeliya"))).andReturn());
        assertNull(operator.get("components"), "details are for administrators only");
    }

    @Test
    @DisplayName("Administrators see db, disk, log watcher and ingestion components")
    void adminSeesComponents() throws Exception {
        JsonNode health = body(mvc.perform(get("/actuator/health").with(as("admin"))).andReturn());
        JsonNode components = health.get("components");
        assertNotNull(components, health.toString());
        for (String c : new String[] {"db", "diskSpace", "logWatcher", "ingestion"}) {
            assertEquals("UP", components.path(c).path("status").asText(), c + " in " + components);
        }
        assertTrue(components.get("ingestion").get("details").get("spoolWritable").asBoolean());
        assertFalse(health.toString().contains("password"), "no secrets in health details");
    }

    @Test
    void probesAndInfo() throws Exception {
        assertEquals("UP", body(mvc.perform(get("/actuator/health/liveness")).andReturn()).get("status").asText());
        assertEquals("UP", body(mvc.perform(get("/actuator/health/readiness")).andReturn()).get("status").asText());
        JsonNode info = body(mvc.perform(get("/actuator/info")).andReturn());
        assertEquals("NiB Monitor", info.get("app").get("name").asText());
        assertFalse(info.get("app").get("version").asText().isBlank());
    }

    @Test
    @DisplayName("Every other actuator endpoint is closed, even for administrators")
    void otherActuatorEndpointsAreClosed() throws Exception {
        for (String path : new String[] {"/actuator/env", "/actuator/beans", "/actuator/configprops", "/actuator/heapdump",
                "/actuator/loggers", "/actuator/mappings", "/actuator/threaddump", "/actuator"}) {
            int anon = statusOf(get(path));
            int admin = statusOf(get(path).with(as("admin")));
            assertTrue(anon == 401 || anon == 403 || anon == 404, path + " anonymous " + anon);
            assertTrue(admin == 403 || admin == 404, path + " admin " + admin);
        }
        int shutdown = statusOf(post("/actuator/shutdown").with(as("admin")));
        assertTrue(shutdown == 403 || shutdown == 404, "shutdown " + shutdown);
    }

    @Test
    @DisplayName("OpenAPI / Swagger UI are disabled outside the dev profile")
    void apiDocsDisabled() throws Exception {
        var res = mvc.perform(get("/v3/api-docs").with(as("admin"))).andReturn().getResponse();
        assertNotEquals(200, res.getStatus(), "API description exposed: " + res.getContentAsString());
        assertNotEquals(200, statusOf(get("/swagger-ui/index.html")));
        assertNotEquals(200, statusOf(get("/docs")));
        assertNotEquals(302, statusOf(get("/docs")), "no redirect into a documentation UI");
    }
}
