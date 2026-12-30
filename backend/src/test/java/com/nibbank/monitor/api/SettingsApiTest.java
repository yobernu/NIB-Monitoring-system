package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingKeys;
import com.nibbank.monitor.settings.SettingsCatalog;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Run-time settings: only administrators may read or change them, values are validated against the catalogue,
 * and a change takes effect immediately for the services that read it.
 */
class SettingsApiTest extends AbstractIntegrationTest {

    @Autowired SettingsService settings;

    /**
     * Other tests share this Spring context and its database, so every test here puts the settings back to the
     * state application-test.yml seeded them in.
     */
    @AfterEach
    void restoreSeededValues() {
        settings.resetToDefaults("SYSTEM");
        settings.update(Map.of(
            SettingKeys.ALERTS_LIVE_WINDOW_MINUTES, "0",
            SettingKeys.ALERT_RULES_ENABLED, "false",
            SettingKeys.LOGIN_MAX_ATTEMPTS_PER_IP, "100000"), "SYSTEM");
    }

    private JsonNode setting(JsonNode body, String key) {
        for (JsonNode group : body.get("groups")) {
            for (JsonNode s : group.get("settings")) {
                if (key.equals(s.get("key").asText())) {
                    return s;
                }
            }
        }
        throw new AssertionError("setting not listed: " + key);
    }

    private int update(String user, Map<String, String> values) throws Exception {
        return statusOf(put("/api/admin/settings")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("values", values)))
            .with(as(user)));
    }

    @Test
    @DisplayName("Every catalogue setting is listed with its value, default and range")
    void listsEverySetting() throws Exception {
        JsonNode body = body(mvc.perform(get("/api/admin/settings").with(as("admin"))).andReturn());
        int listed = 0;
        for (JsonNode group : body.get("groups")) {
            assertFalse(group.get("label").asText().isBlank());
            listed += group.get("settings").size();
        }
        assertEquals(SettingsCatalog.definitions().size(), listed);
        assertEquals(SettingsCatalog.definitions().size(), body.get("total").asInt());

        JsonNode burst = setting(body, SettingKeys.ALERT_RULES_BURST_THRESHOLD);
        assertEquals("INTEGER", burst.get("type").asText());
        assertEquals("5", burst.get("defaultValue").asText());
        assertEquals(1, burst.get("min").asInt());
        assertFalse(burst.get("description").asText().isBlank());
    }

    @Test
    @DisplayName("Only an administrator may read or change settings")
    void adminOnly() throws Exception {
        assertEquals(403, statusOf(get("/api/admin/settings").with(as("emeliya"))));
        assertEquals(403, update("hilwa", Map.of(SettingKeys.EXPORT_MAX_ROWS, "500")));
        assertEquals(401, statusOf(get("/api/admin/settings")));
        assertEquals(200, statusOf(get("/api/admin/settings").with(as("admin"))));
    }

    @Test
    @DisplayName("A change is stored, visible to the service that reads it, and recorded with the operator")
    void changeTakesEffect() throws Exception {
        assertEquals(200, update("admin", Map.of(SettingKeys.ALERT_RULES_BURST_THRESHOLD, "9",
            SettingKeys.EXPORT_MAX_ROWS, "250")));

        assertEquals(9, settings.integer(SettingKeys.ALERT_RULES_BURST_THRESHOLD));
        assertEquals(250, settings.integer(SettingKeys.EXPORT_MAX_ROWS));

        JsonNode body = body(mvc.perform(get("/api/admin/settings").with(as("admin"))).andReturn());
        JsonNode burst = setting(body, SettingKeys.ALERT_RULES_BURST_THRESHOLD);
        assertEquals("9", burst.get("value").asText());
        assertEquals("admin", burst.get("updatedBy").asText());
        assertFalse(burst.get("updatedAt").isNull());
    }

    @Test
    @DisplayName("An invalid value is refused and nothing in the submission is stored")
    void validationIsAllOrNothing() throws Exception {
        int before = settings.integer(SettingKeys.RETENTION_LOGS_DAYS);
        Map<String, String> values = new HashMap<>();
        values.put(SettingKeys.RETENTION_LOGS_DAYS, "7");
        values.put(SettingKeys.ALERT_RULES_BURST_THRESHOLD, "0"); // below the minimum
        assertEquals(400, update("admin", values));
        assertEquals(before, settings.integer(SettingKeys.RETENTION_LOGS_DAYS), "the valid value was not stored either");

        assertEquals(400, update("admin", Map.of(SettingKeys.ALERT_EMAIL_TO, "not-an-address")));
        assertEquals(400, update("admin", Map.of(SettingKeys.RETENTION_CRON, "every night")));
        assertEquals(400, update("admin", Map.of("nib.made.up", "1")));
        assertEquals(400, update("admin", Map.of(SettingKeys.ALERT_RULES_ENABLED, "perhaps")));
    }

    @Test
    @DisplayName("Values are normalised: a recipient list keeps its addresses, spacing is dropped")
    void normalisesValues() throws Exception {
        assertEquals(200, update("admin", Map.of(SettingKeys.ALERT_EMAIL_TO, " noc@nibbank.et ,  risk@nibbank.et ")));
        assertEquals("noc@nibbank.et,risk@nibbank.et", settings.text(SettingKeys.ALERT_EMAIL_TO));
    }

    @Test
    @DisplayName("Reset restores every shipped default")
    void resetRestoresDefaults() throws Exception {
        assertEquals(200, update("admin", Map.of(SettingKeys.ALERT_RULES_BURST_THRESHOLD, "42")));
        assertEquals(200, statusOf(post("/api/admin/settings/reset").with(as("admin"))));
        assertEquals(5, settings.integer(SettingKeys.ALERT_RULES_BURST_THRESHOLD));
        assertFalse(settings.flag(SettingKeys.RETENTION_ENABLED));
    }

    @Test
    @DisplayName("Settings seeded from this deployment's configuration keep its values")
    void seedsFromTheEnvironment() {
        // application-test.yml still sets these; they were read once, into app_settings
        assertEquals(0, settings.integer(SettingKeys.ALERTS_LIVE_WINDOW_MINUTES));
        assertFalse(settings.flag(SettingKeys.ALERT_RULES_ENABLED));
        assertEquals(100_000, settings.integer(SettingKeys.LOGIN_MAX_ATTEMPTS_PER_IP));
    }
}
