package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.User;
import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingKeys;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The sign-in lockout uses the values on the settings page at the moment of the attempt. Reproduces the report
 * that a lockout of one attempt let the next-but-one sign-in through.
 */
class LoginLockoutSettingTest extends AbstractIntegrationTest {

    private static final String PASSWORD = "QaLockout2026!";

    @Autowired SettingsService settings;

    private String username;

    @AfterEach
    void restore() {
        settings.update(Map.of(
            SettingKeys.LOGIN_MAX_ATTEMPTS_PER_USER, "5",
            SettingKeys.LOGIN_MAX_ATTEMPTS_PER_IP, "100000",
            SettingKeys.LOGIN_LOCK_MINUTES, "15",
            SettingKeys.LOGIN_WINDOW_MINUTES, "15"), "SYSTEM");
        if (username != null) {
            loginAttempts.reset(username);
        }
    }

    private int attempt(String password) throws Exception {
        return statusOf(post("/api/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("username", username, "password", password))));
    }

    @Test
    @DisplayName("With one allowed failure the account stays locked — the correct password is refused too")
    void oneAttemptLocksUntilTheLockExpires() throws Exception {
        User user = createActiveUser(uniqueName("qa_lock"), PASSWORD);
        username = user.getUsername();
        settings.update(Map.of(SettingKeys.LOGIN_MAX_ATTEMPTS_PER_USER, "1"), "SYSTEM");

        assertEquals(401, attempt("wrong-password"), "first failure is a plain rejection");
        assertEquals(429, attempt("wrong-password"), "second attempt is locked out");
        assertEquals(429, attempt("wrong-password"), "third attempt is still locked out");
        assertEquals(429, attempt(PASSWORD), "the correct password must not bypass the lockout");
    }

    @Test
    @DisplayName("A tighter limit applies to the next attempt, without a restart")
    void changeAppliesImmediately() throws Exception {
        User user = createActiveUser(uniqueName("qa_lock"), PASSWORD);
        username = user.getUsername();

        settings.update(Map.of(SettingKeys.LOGIN_MAX_ATTEMPTS_PER_USER, "3"), "SYSTEM");
        assertEquals(401, attempt("wrong-password"));
        assertEquals(401, attempt("wrong-password"));

        settings.update(Map.of(SettingKeys.LOGIN_MAX_ATTEMPTS_PER_USER, "2"), "SYSTEM");
        assertEquals(429, attempt("wrong-password"), "already over the new limit");
    }

    @Test
    @DisplayName("An administrator can unlock a locked account without changing its password")
    void adminUnlocksWithoutResettingThePassword() throws Exception {
        User user = createActiveUser(uniqueName("qa_lock"), PASSWORD);
        username = user.getUsername();
        settings.update(Map.of(SettingKeys.LOGIN_MAX_ATTEMPTS_PER_USER, "1"), "SYSTEM");

        assertEquals(401, attempt("wrong-password"));
        assertEquals(429, attempt(PASSWORD), "locked out");
        assertTrue(lockedFlagOf(user.getId()), "the staff list shows the account as locked");

        assertEquals(200, statusOf(post("/api/users/" + user.getId() + "/unlock").with(as("admin"))));

        assertFalse(lockedFlagOf(user.getId()), "no longer reported as locked");
        assertEquals(200, attempt(PASSWORD), "the original password still works after an unlock");
    }

    @Test
    @DisplayName("Unlocking is administrators only")
    void unlockIsAdminOnly() throws Exception {
        User user = createActiveUser(uniqueName("qa_lock"), PASSWORD);
        username = user.getUsername();

        assertEquals(403, statusOf(post("/api/users/" + user.getId() + "/unlock").with(as("emeliya"))));
        assertEquals(401, statusOf(post("/api/users/" + user.getId() + "/unlock")));
    }

    @Test
    @DisplayName("Clearing every lockout releases an address throttle, which a per-account unlock cannot")
    void clearingEveryLockoutReleasesTheAddress() throws Exception {
        User user = createActiveUser(uniqueName("qa_lock"), PASSWORD);
        username = user.getUsername();
        // The administrator signs in first: once the address is throttled nobody on it can obtain a token,
        // so the way back is an administrator who already holds one.
        var admin = as("admin");
        settings.update(Map.of(SettingKeys.LOGIN_MAX_ATTEMPTS_PER_IP, "1"), "SYSTEM");

        assertEquals(401, attempt("wrong-password"));
        assertEquals(429, attempt(PASSWORD), "the address is throttled");

        assertEquals(200, statusOf(post("/api/users/" + user.getId() + "/unlock").with(admin)));
        assertEquals(429, attempt(PASSWORD), "unlocking the account leaves the address throttled");

        assertEquals(200, statusOf(post("/api/users/lockouts/clear").with(admin)));
        assertEquals(200, attempt(PASSWORD), "clearing every lockout lets the address through");
    }

    /** The {@code locked} flag the staff list reports for one account. */
    private boolean lockedFlagOf(Long id) throws Exception {
        JsonNode body = body(mvc.perform(get("/api/users/" + id).with(as("admin"))).andReturn());
        return body.get("locked").asBoolean();
    }
}
