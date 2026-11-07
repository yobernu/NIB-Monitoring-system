package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Forced password change, self-service change, logout/token revocation and login lockout. */
class PasswordAndSessionTest extends AbstractIntegrationTest {

    private int changePassword(String token, String current, String next) throws Exception {
        return statusOf(put("/api/auth/password").with(bearer(token)).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("currentPassword", current, "newPassword", next))));
    }

    @Test
    @DisplayName("Admin-created user: only /api/auth/** until the temporary password is changed")
    void forcedPasswordChangeFlow() throws Exception {
        String name = uniqueName("qa_newhire");
        mvc.perform(post("/api/users").with(as("tiruwork")).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("username", name, "password", "Temporary#Pass2026", "fullName", "New Hire",
                "email", name + "@nibbank.et", "roles", java.util.List.of("ROLE_SUPPORT")))));

        MvcResult loginRes = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("username", name, "password", "Temporary#Pass2026")))).andReturn();
        JsonNode login = body(loginRes);
        assertTrue(login.get("passwordChangeRequired").asBoolean());
        String tempToken = login.get("token").asText();

        MvcResult blocked = mvc.perform(get("/api/logs").with(bearer(tempToken))).andReturn();
        assertEquals(403, blocked.getResponse().getStatus());
        assertEquals("PASSWORD_CHANGE_REQUIRED", body(blocked).get("code").asText());
        assertEquals(200, statusOf(get("/api/auth/me").with(bearer(tempToken))), "/api/auth/me must stay reachable");

        assertEquals(400, changePassword(tempToken, "wrong-current", "Brand#NewPass2026"), "wrong current password");
        assertEquals(400, changePassword(tempToken, "Temporary#Pass2026", "weakpass"), "policy violation");
        assertEquals(400, changePassword(tempToken, "Temporary#Pass2026", "Temporary#Pass2026"), "reuse of current password");

        Thread.sleep(1100); // JWT iat has 1-second resolution
        MvcResult changed = mvc.perform(put("/api/auth/password").with(bearer(tempToken)).contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("currentPassword", "Temporary#Pass2026", "newPassword", "Brand#NewPass2026")))).andReturn();
        assertEquals(200, changed.getResponse().getStatus());
        JsonNode changedBody = body(changed);
        assertFalse(changedBody.get("passwordChangeRequired").asBoolean());
        String newToken = changedBody.get("token").asText();

        assertEquals(401, statusOf(get("/api/logs").with(bearer(tempToken))), "pre-change token must be revoked");
        assertEquals(200, statusOf(get("/api/logs").with(bearer(newToken))));
        assertThrows(IllegalStateException.class, () -> login(name, "Temporary#Pass2026"));
        assertNotNull(login(name, "Brand#NewPass2026"));
    }

    @Test
    @DisplayName("Logout revokes every token issued before it")
    void logoutRevokesTokens() throws Exception {
        String name = uniqueName("qa_logout");
        createActiveUser(name, "Str0ng!Passw0rd", "ROLE_SUPPORT");
        String token = login(name, "Str0ng!Passw0rd");
        assertEquals(200, statusOf(get("/api/logs").with(bearer(token))));

        Thread.sleep(1100);
        assertEquals(204, statusOf(post("/api/auth/logout").with(bearer(token))));
        assertEquals(401, statusOf(get("/api/logs").with(bearer(token))));
        assertEquals(401, statusOf(post("/api/auth/logout")), "logout requires authentication");
    }

    @Test
    @DisplayName("Role changes apply immediately to existing tokens (authorities are not baked into the JWT)")
    void roleChangeTakesEffectImmediately() throws Exception {
        String name = uniqueName("qa_demote");
        Long id = createActiveUser(name, "Str0ng!Passw0rd", "ROLE_OPERATOR").getId();
        String token = login(name, "Str0ng!Passw0rd");
        assertEquals(200, statusOf(get("/api/alerts").with(bearer(token))));

        mvc.perform(put("/api/users/" + id + "/roles").with(as("tiruwork")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"roles\":[\"ROLE_SUPPORT\"]}"));
        assertEquals(403, statusOf(get("/api/alerts").with(bearer(token))));
    }

    @Test
    @DisplayName("Lockout: 5 failures lock the username (429) even for the correct password; admin reset unlocks")
    void loginLockout() throws Exception {
        String name = uniqueName("qa_lockout");
        Long id = createActiveUser(name, "Correct#Pass2026", "ROLE_SUPPORT").getId();

        for (int i = 0; i < 5; i++) {
            assertEquals(401, statusOf(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("username", name, "password", "wrong-" + i)))));
        }
        MvcResult locked = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("username", name, "password", "Correct#Pass2026")))).andReturn();
        assertEquals(429, locked.getResponse().getStatus());
        assertEquals("TOO_MANY_REQUESTS", body(locked).get("code").asText());

        mvc.perform(put("/api/users/" + id + "/password").with(as("tiruwork")).contentType(MediaType.APPLICATION_JSON)
            .content("{\"newPassword\":\"Reset#Pass20260\"}"));
        assertNotNull(login(name, "Reset#Pass20260"), "admin reset must clear the lockout");
    }

    @Test
    @DisplayName("Lockout also applies to non-existent usernames (no account enumeration via 429)")
    void lockoutForUnknownUsername() throws Exception {
        String ghost = uniqueName("qa_ghost");
        for (int i = 0; i < 5; i++) {
            statusOf(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("username", ghost, "password", "x"))));
        }
        assertEquals(429, statusOf(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("username", ghost, "password", "x")))));
    }

    @Test
    void lastLoginIsRecorded() throws Exception {
        String name = uniqueName("qa_lastlogin");
        createActiveUser(name, "Str0ng!Passw0rd", "ROLE_SUPPORT");
        login(name, "Str0ng!Passw0rd");
        assertNotNull(userRepo.findByUsername(name).orElseThrow().getLastLoginAt());
    }
}
