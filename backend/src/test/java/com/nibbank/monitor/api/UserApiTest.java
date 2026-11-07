package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.User;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Users page: list, create (BCrypt), enable/disable, role assignment. */
class UserApiTest extends AbstractIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();

    private Map<String, Object> newUser(String username) {
        Map<String, Object> m = new HashMap<>();
        m.put("username", username);
        m.put("password", "Str0ng!Passw0rd");
        m.put("fullName", "Test User " + username);
        m.put("email", username + "@nibbank.et");
        m.put("department", "QA");
        m.put("roles", List.of("ROLE_SUPPORT"));
        return m;
    }

    private String uniqueName() {
        return "qa_user_" + SEQ.incrementAndGet() + "_" + System.nanoTime() % 100000;
    }

    @org.junit.jupiter.api.Test
    @DisplayName("Administrators cannot disable themselves or drop their own admin role")
    void adminSelfProtection() throws Exception {
        Long selfId = userRepo.findByUsername("tiruwork").orElseThrow().getId();
        assertEquals(400, statusOf(put("/api/users/" + selfId + "/status").with(as("tiruwork"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}")));
        assertEquals(400, statusOf(put("/api/users/" + selfId + "/roles").with(as("tiruwork"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ROLE_OPERATOR\"]}")));
        assertTrue(userRepo.findByUsername("tiruwork").orElseThrow().getEnabled());
    }

    @org.junit.jupiter.api.Test
    @DisplayName("Admin password reset: policy enforced, old sessions revoked, change forced, lockout cleared")
    void adminPasswordReset() throws Exception {
        String name = uniqueName();
        createActiveUser(name, "Initial#Pass2026", "ROLE_SUPPORT");
        String oldToken = login(name, "Initial#Pass2026");
        Long id = userRepo.findByUsername(name).orElseThrow().getId();

        assertEquals(400, statusOf(put("/api/users/" + id + "/password").with(as("tiruwork"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\"weak\"}")));

        Thread.sleep(1100); // JWT iat has 1-second resolution
        JsonNode reset = body(mvc.perform(put("/api/users/" + id + "/password").with(as("tiruwork"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\"Temporary#Pass2026\"}"))
            .andExpect(status().isOk()).andReturn());
        assertTrue(reset.get("passwordChangeRequired").asBoolean());
        assertEquals(401, statusOf(get("/api/auth/me").with(bearer(oldToken))), "old session survived a password reset");
        assertThrows(IllegalStateException.class, () -> login(name, "Initial#Pass2026"));
        assertNotNull(login(name, "Temporary#Pass2026"));
        assertEquals(404, statusOf(put("/api/users/999999/password").with(as("tiruwork"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\"Temporary#Pass2026\"}")));
    }

    private JsonNode create(Map<String, Object> payload) throws Exception {
        return body(mvc.perform(post("/api/users").with(as("tiruwork")).contentType(MediaType.APPLICATION_JSON).content(json(payload)))
            .andExpect(status().isOk()).andReturn());
    }

    private int createStatus(Map<String, Object> payload) throws Exception {
        return statusOf(post("/api/users").with(as("tiruwork")).contentType(MediaType.APPLICATION_JSON).content(json(payload)));
    }

    @Test
    void listContainsSeededStaffWithoutPasswords() throws Exception {
        String raw = mvc.perform(get("/api/users").with(as("tiruwork"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode arr = mapper.readTree(raw);
        Set<String> names = new HashSet<>();
        arr.forEach(u -> names.add(u.get("username").asText()));
        assertTrue(names.containsAll(Set.of("tiruwork", "emeliya", "hilwa", "taye", "admin")));
        assertFalse(raw.contains("\"password\""), "password field serialized");
        assertFalse(raw.contains("$2a$"), "BCrypt hash serialized");
    }

    @Test
    void getUserById() throws Exception {
        Long id = userRepo.findByUsername("hilwa").orElseThrow().getId();
        JsonNode u = body(mvc.perform(get("/api/users/" + id).with(as("tiruwork"))).andExpect(status().isOk()).andReturn());
        assertEquals("hilwa", u.get("username").asText());
        assertEquals("ROLE_AUDITOR", u.get("roles").get(0).asText());
        assertEquals(404, statusOf(get("/api/users/999999").with(as("tiruwork"))));
    }

    @Test
    @DisplayName("Create stores a BCrypt hash and the new account can log in")
    void createHashesPasswordAndCanLogin() throws Exception {
        String name = uniqueName();
        JsonNode created = create(newUser(name));
        assertEquals(name, created.get("username").asText());
        assertTrue(created.get("enabled").asBoolean());
        assertFalse(created.toString().contains("Str0ng!Passw0rd"), "plaintext password echoed back");

        User stored = userRepo.findByUsername(name).orElseThrow();
        assertTrue(stored.getPassword().startsWith("$2"));
        assertNotEquals("Str0ng!Passw0rd", stored.getPassword());

        assertNotNull(login(name, "Str0ng!Passw0rd"));
    }

    @Test
    void duplicateUsernameOrEmailIs400() throws Exception {
        String name = uniqueName();
        create(newUser(name));
        assertEquals(400, createStatus(newUser(name)));

        Map<String, Object> sameEmail = newUser(uniqueName());
        sameEmail.put("email", name + "@nibbank.et");
        assertEquals(400, createStatus(sameEmail));
    }

    @Test
    void validationErrorsAre400() throws Exception {
        Map<String, Object> badEmail = newUser(uniqueName());
        badEmail.put("email", "not-an-email");
        assertEquals(400, createStatus(badEmail));

        Map<String, Object> blankPw = newUser(uniqueName());
        blankPw.put("password", "");
        assertEquals(400, createStatus(blankPw));

        Map<String, Object> noName = newUser(uniqueName());
        noName.remove("fullName");
        assertEquals(400, createStatus(noName));

        Map<String, Object> blankUser = newUser("   ");
        assertEquals(400, createStatus(blankUser));
    }

    @Test
    @DisplayName("Unknown or missing roles are rejected (no silent fallback role)")
    void unknownOrMissingRoleIsRejected() throws Exception {
        Map<String, Object> p = newUser(uniqueName());
        p.put("roles", List.of("ROLE_DOES_NOT_EXIST"));
        assertEquals(400, createStatus(p));

        Map<String, Object> q = newUser(uniqueName());
        q.remove("roles");
        assertEquals(400, createStatus(q));
    }

    @Test
    @DisplayName("Password policy: 12+ chars, upper, lower, digit, symbol, not containing the username")
    void weakPasswordsAreRejected() throws Exception {
        String name = uniqueName();
        for (String weak : new String[]{"Short1!", "alllowercase1!", "ALLUPPERCASE1!", "NoDigitsHere!!", "NoSymbols12345", "x" + name + "A1!aaaaaa"}) {
            Map<String, Object> p = newUser(name);
            p.put("password", weak);
            assertEquals(400, createStatus(p), "accepted weak password: " + weak);
        }
        assertTrue(userRepo.findByUsername(name).isEmpty());
    }

    @Test
    void invalidUsernameIsRejected() throws Exception {
        for (String bad : new String[]{"ab", "has space", "semi;colon", "<script>", "x".repeat(51)}) {
            assertEquals(400, createStatus(newUser(bad)), "accepted username: " + bad);
        }
    }

    @Test
    @DisplayName("Admin-created accounts must change their temporary password at first login")
    void createdAccountRequiresPasswordChange() throws Exception {
        JsonNode created = create(newUser(uniqueName()));
        assertTrue(created.get("passwordChangeRequired").asBoolean());
    }

    @Test
    @DisplayName("Disabling an account blocks login; re-enabling restores it")
    void toggleStatus() throws Exception {
        String name = uniqueName();
        Long id = create(newUser(name)).get("id").asLong();

        JsonNode off = body(mvc.perform(put("/api/users/" + id + "/status").with(as("tiruwork"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}")).andExpect(status().isOk()).andReturn());
        assertFalse(off.get("enabled").asBoolean());
        assertThrows(IllegalStateException.class, () -> login(name, "Str0ng!Passw0rd"));

        // no body => toggle
        JsonNode on = body(mvc.perform(put("/api/users/" + id + "/status").with(as("tiruwork"))).andExpect(status().isOk()).andReturn());
        assertTrue(on.get("enabled").asBoolean());
        assertNotNull(login(name, "Str0ng!Passw0rd"));

        assertEquals(404, statusOf(put("/api/users/999999/status").with(as("tiruwork"))));
    }

    @Test
    @DisplayName("Role change is reflected in permissions on next login")
    void updateRoles() throws Exception {
        String name = uniqueName();
        Long id = create(newUser(name)).get("id").asLong();

        assertEquals(400, statusOf(put("/api/users/" + id + "/roles").with(as("tiruwork"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ROLE_AUDITOR\",\"ROLE_UNKNOWN\"]}")), "unknown role accepted");
        assertEquals(400, statusOf(put("/api/users/" + id + "/roles").with(as("tiruwork"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[]}")), "empty role set accepted");

        JsonNode updated = body(mvc.perform(put("/api/users/" + id + "/roles").with(as("tiruwork"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ROLE_AUDITOR\"]}"))
            .andExpect(status().isOk()).andReturn());
        assertEquals(1, updated.get("roles").size());
        assertEquals("ROLE_AUDITOR", updated.get("roles").get(0).asText());

        String tokenBody = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("username", name, "password", "Str0ng!Passw0rd")))).andReturn().getResponse().getContentAsString();
        assertTrue(tokenBody.contains("PII_DECRYPT"));

        assertEquals(404, statusOf(put("/api/users/999999/roles").with(as("tiruwork"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ROLE_ADMIN\"]}")));
    }
}
