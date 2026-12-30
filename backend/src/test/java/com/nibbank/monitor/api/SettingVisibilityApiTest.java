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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Which parameters an administrator sees on the settings page.
 * <p>
 * Two things decide it: {@code common} — a property of the parameter, the same for everyone, that says whether
 * the page opens on it — and {@code hidden}, which is one administrator's own preference. What matters here is
 * that neither changes what a parameter is worth or what the monitor does with it, and that one administrator's
 * preference never reaches another's page.
 */
class SettingVisibilityApiTest extends AbstractIntegrationTest {

    @Autowired SettingsService settings;

    /** Other tests share this context and database: leave no preference and no changed value behind. */
    @AfterEach
    void clearPreferencesAndValues() {
        jdbc.update("DELETE FROM app_settings_hidden");
        settings.resetToDefaults("SYSTEM");
        settings.update(Map.of(
            SettingKeys.ALERTS_LIVE_WINDOW_MINUTES, "0",
            SettingKeys.ALERT_RULES_ENABLED, "false",
            SettingKeys.LOGIN_MAX_ATTEMPTS_PER_IP, "100000"), "SYSTEM");
    }

    private JsonNode page(String user) throws Exception {
        return body(mvc.perform(get("/api/admin/settings").with(as(user))).andReturn());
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

    private List<String> hiddenOf(JsonNode body) {
        List<String> keys = new ArrayList<>();
        body.get("hidden").forEach(k -> keys.add(k.asText()));
        return keys;
    }

    private int hide(String user, List<String> keys) throws Exception {
        return statusOf(put("/api/admin/settings/hidden")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("keys", keys)))
            .with(as(user)));
    }

    @Test
    @DisplayName("Every setting says whether the page opens on it, and the common ones are a real subset")
    void marksTheCommonParameters() throws Exception {
        JsonNode body = page("admin");
        int common = 0;
        int listed = 0;
        for (JsonNode group : body.get("groups")) {
            for (JsonNode s : group.get("settings")) {
                assertTrue(s.has("common"), s.get("key").asText() + " does not say whether it is common");
                assertFalse(s.get("hidden").asBoolean(), "nothing is hidden before an administrator hides it");
                listed++;
                if (s.get("common").asBoolean()) {
                    common++;
                }
            }
        }
        assertEquals(SettingsCatalog.definitions().size(), listed);
        assertEquals(SettingsCatalog.commonKeys().size(), common);
        // A "Common" view that is empty, or that is the whole catalogue, would not be worth the tab.
        assertTrue(common > 0 && common < listed, "common=" + common + " of " + listed);
    }

    @Test
    @DisplayName("What one administrator hides stays off their page alone")
    void hidingIsPerAdministrator() throws Exception {
        assertEquals(200, hide("admin", List.of(SettingKeys.WATCHER_GZIP_MAX_RATIO)));

        JsonNode mine = page("admin");
        assertTrue(setting(mine, SettingKeys.WATCHER_GZIP_MAX_RATIO).get("hidden").asBoolean());
        assertEquals(List.of(SettingKeys.WATCHER_GZIP_MAX_RATIO), hiddenOf(mine));
        // Still listed, so the Hidden view can offer it back.
        assertEquals(SettingsCatalog.definitions().size(),
            mine.get("groups").findValues("settings").stream().mapToInt(JsonNode::size).sum());

        JsonNode theirs = page("tiruwork");
        assertFalse(setting(theirs, SettingKeys.WATCHER_GZIP_MAX_RATIO).get("hidden").asBoolean(),
            "a colleague must not lose a control because another administrator tidied their own page");
        assertEquals(List.of(), hiddenOf(theirs));
    }

    @Test
    @DisplayName("Hiding a parameter changes neither its value nor what the monitor does with it")
    void hidingChangesNoBehaviour() throws Exception {
        int before = settings.integer(SettingKeys.ALERT_RULES_BURST_THRESHOLD);

        assertEquals(200, hide("admin", List.of(SettingKeys.ALERT_RULES_BURST_THRESHOLD)));
        assertEquals(before, settings.integer(SettingKeys.ALERT_RULES_BURST_THRESHOLD));

        // Hiding is a view preference, not a lock: the parameter is still editable through the API, and the
        // value the page shows for it is the live one.
        assertEquals(200, statusOf(put("/api/admin/settings")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("values", Map.of(SettingKeys.ALERT_RULES_BURST_THRESHOLD, "9"))))
            .with(as("admin"))));
        assertEquals(9, settings.integer(SettingKeys.ALERT_RULES_BURST_THRESHOLD));
        assertEquals("9", setting(page("admin"), SettingKeys.ALERT_RULES_BURST_THRESHOLD).get("value").asText());
    }

    @Test
    @DisplayName("The set sent is the whole set: it replaces what was there, and sending it twice changes nothing")
    void theSetIsReplacedNotMerged() throws Exception {
        assertEquals(200, hide("admin", List.of(SettingKeys.WATCHER_MAX_DEPTH, SettingKeys.WATCHER_STABLE_SCANS)));
        assertEquals(List.of(SettingKeys.WATCHER_MAX_DEPTH, SettingKeys.WATCHER_STABLE_SCANS).size(),
            hiddenOf(page("admin")).size());

        assertEquals(200, hide("admin", List.of(SettingKeys.WATCHER_MAX_DEPTH, SettingKeys.WATCHER_STABLE_SCANS)));
        assertEquals(2, hiddenOf(page("admin")).size(), "sending the same set again must not double up");

        assertEquals(200, hide("admin", List.of(SettingKeys.EXPORT_MAX_ROWS)));
        assertEquals(List.of(SettingKeys.EXPORT_MAX_ROWS), hiddenOf(page("admin")),
            "the keys left out are shown again");

        assertEquals(200, hide("admin", List.of(SettingKeys.EXPORT_MAX_ROWS, SettingKeys.EXPORT_MAX_ROWS)));
        assertEquals(List.of(SettingKeys.EXPORT_MAX_ROWS), hiddenOf(page("admin")), "a repeated key collapses");
    }

    @Test
    @DisplayName("An empty list puts every parameter back on the page")
    void emptyListShowsEverythingAgain() throws Exception {
        assertEquals(200, hide("admin", List.of(SettingKeys.RETENTION_CRON, SettingKeys.LOGS_QUERY_TIMEOUT_MS)));
        assertEquals(2, hiddenOf(page("admin")).size());

        assertEquals(200, hide("admin", List.of()));
        assertEquals(List.of(), hiddenOf(page("admin")));
        assertFalse(setting(page("admin"), SettingKeys.RETENTION_CRON).get("hidden").asBoolean());
    }

    @Test
    @DisplayName("A key the catalogue does not know is refused, and nothing is stored")
    void unknownKeyIsRefused() throws Exception {
        assertEquals(200, hide("admin", List.of(SettingKeys.RETENTION_CRON)));

        assertEquals(400, hide("admin", List.of(SettingKeys.LOGS_COUNT_CAP, "database.password")));
        assertEquals(List.of(SettingKeys.RETENTION_CRON), hiddenOf(page("admin")),
            "a refused request must leave the stored set exactly as it was");

        assertEquals(400, statusOf(put("/api/admin/settings/hidden")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}")
            .with(as("admin"))), "keys is required; an empty list is how everything is shown again");
    }

    @Test
    @DisplayName("Only administrators may read the page or change what it shows")
    void onlyAdministrators() throws Exception {
        assertEquals(403, hide("emeliya", List.of(SettingKeys.RETENTION_CRON)));
        assertEquals(403, hide("hilwa", List.of()));
        assertEquals(403, statusOf(get("/api/admin/settings").with(as("taye"))));
    }
}
