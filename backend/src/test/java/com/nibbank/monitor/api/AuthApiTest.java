package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.User;
import com.nibbank.monitor.security.JwtTokenProvider;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MvcResult;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** NFR-1.2 JWT login + RAD §2 persona permissions. */
class AuthApiTest extends AbstractIntegrationTest {

    @org.junit.jupiter.api.AfterEach
    void clearLockouts() {
        // failed-login tests below must not lock the shared personas for other test classes
        for (String u : PASSWORDS.keySet()) {
            loginAttempts.reset(u);
        }
    }

    @Test
    @DisplayName("Login response exposes passwordChangeRequired and feature flags")
    void loginResponseShape() throws Exception {
        JsonNode b = body(doLogin("taye", PASSWORDS.get("taye")));
        assertFalse(b.get("passwordChangeRequired").asBoolean());
        assertTrue(b.get("features").has("simulationEnabled"));
    }

    @Test
    @DisplayName("Error responses use the uniform JSON shape and never leak internals")
    void errorBodyShape() throws Exception {
        MvcResult res = doLogin("emeliya", "wrong-password");
        JsonNode b = body(res);
        assertEquals(401, b.get("status").asInt());
        assertEquals("UNAUTHENTICATED", b.get("code").asText());
        assertEquals("Invalid username or password", b.get("message").asText());
        assertEquals("/api/auth/login", b.get("path").asText());
        String raw = res.getResponse().getContentAsString();
        assertFalse(raw.contains("Exception") || raw.contains("trace"), raw);
    }

    private MvcResult doLogin(String username, String password) throws Exception {
        Map<String, Object> payload = new HashMap<>();
        payload.put("username", username);
        payload.put("password", password);
        try {
            return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(payload))).andReturn();
        } catch (jakarta.servlet.ServletException e) {
            fail("login threw unhandled exception: " + e.getCause());
            return null;
        }
    }

    @ParameterizedTest(name = "{0} -> {1} with {2}")
    @CsvSource(delimiter = ';', value = {
        "tiruwork;ROLE_ADMIN;LOGS_VIEW,LOGS_EXPORT,SERVERS_MANAGE,PII_DECRYPT,ALERTS_MANAGE,CHAT_ACCESS",
        "emeliya;ROLE_OPERATOR;LOGS_VIEW,LOGS_EXPORT,SERVERS_MANAGE,ALERTS_MANAGE,CHAT_ACCESS",
        "hilwa;ROLE_AUDITOR;LOGS_VIEW,PII_DECRYPT",
        "taye;ROLE_SUPPORT;LOGS_VIEW,CHAT_ACCESS"
    })
    @DisplayName("Each seeded persona logs in with the role & permissions defined in RAD §2")
    void personaLogin(String user, String role, String perms) throws Exception {
        MvcResult res = doLogin(user, PASSWORDS.get(user));
        assertEquals(200, res.getResponse().getStatus());
        JsonNode b = body(res);

        assertFalse(b.get("token").asText().isBlank());
        assertEquals("Bearer", b.get("tokenType").asText());
        assertEquals(user, b.get("username").asText());

        List<String> roles = new ArrayList<>();
        b.get("roles").forEach(n -> roles.add(n.asText()));
        assertEquals(List.of(role), roles);

        Set<String> actualPerms = new HashSet<>();
        b.get("permissions").forEach(n -> actualPerms.add(n.asText()));
        assertEquals(new HashSet<>(Arrays.asList(perms.split(","))), actualPerms);

        assertFalse(res.getResponse().getContentAsString().contains("$2a$"), "password hash must never be returned");
    }

    @Test
    void wrongPasswordIsRejectedWithoutToken() throws Exception {
        MvcResult res = doLogin("emeliya", "wrong-password");
        assertNotEquals(200, res.getResponse().getStatus());
        assertFalse(res.getResponse().getContentAsString().contains("token"));
    }

    @Test
    @DisplayName("Failed login returns 401 Unauthorized (so the UI can distinguish it from 403)")
    void wrongPasswordReturns401() throws Exception {
        assertEquals(401, doLogin("emeliya", "wrong-password").getResponse().getStatus());
    }

    @Test
    @DisplayName("No user enumeration: unknown user and wrong password look identical")
    void unknownUserIndistinguishableFromWrongPassword() throws Exception {
        MvcResult unknown = doLogin("no-such-user", "whatever");
        MvcResult wrongPw = doLogin("emeliya", "whatever");
        assertNotEquals(200, unknown.getResponse().getStatus());
        assertEquals(wrongPw.getResponse().getStatus(), unknown.getResponse().getStatus());
        assertEquals(body(wrongPw).get("message").asText(), body(unknown).get("message").asText());
        assertEquals(body(wrongPw).get("code").asText(), body(unknown).get("code").asText());
    }

    @ParameterizedTest
    @CsvSource(value = {"'',NibOperator2026!", "emeliya,''", "'   ','   '"})
    void blankCredentialsAre400(String u, String p) throws Exception {
        assertEquals(400, doLogin(u, p).getResponse().getStatus());
    }

    @Test
    void malformedJsonIs400() throws Exception {
        assertEquals(400, statusOf(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{not json")));
    }

    @Test
    void sqlInjectionStyleUsernameIsRejected() throws Exception {
        assertNotEquals(200, doLogin("' OR '1'='1", "' OR '1'='1").getResponse().getStatus());
        assertNotEquals(200, doLogin("admin'--", "x").getResponse().getStatus());
    }

    @Test
    void usernameIsCaseSensitiveOrRejected() throws Exception {
        // Must not authenticate a different principal name than the one stored
        MvcResult res = doLogin("EMELIYA", PASSWORDS.get("emeliya"));
        if (res.getResponse().getStatus() == 200) {
            assertEquals("emeliya", body(res).get("username").asText());
        }
    }

    @Test
    void passwordsAreStoredAsBcrypt() {
        for (String u : PASSWORDS.keySet()) {
            User user = userRepo.findByUsername(u).orElseThrow();
            assertTrue(user.getPassword().matches("^\\$2[aby]\\$\\d{2}\\$.{53}$"), u + " password is not a BCrypt hash");
            assertNotEquals(PASSWORDS.get(u), user.getPassword());
        }
    }

    @Test
    void meReturnsCurrentUserForValidToken() throws Exception {
        MvcResult res = mvc.perform(get("/api/auth/me").with(as("hilwa"))).andExpect(status().isOk()).andReturn();
        JsonNode b = body(res);
        assertEquals("hilwa", b.get("username").asText());
        assertTrue(b.get("token").isNull(), "/me must not mint a new token");
    }

    @Test
    @DisplayName("/me without a token returns 401")
    void meWithoutTokenIs401() throws Exception {
        assertEquals(401, statusOf(get("/api/auth/me")));
    }

    @Test
    void meWithGarbageOrTamperedTokenIs401() throws Exception {
        String valid = token("taye");
        String tampered = valid.substring(0, valid.length() - 3) + (valid.endsWith("AAA") ? "BBB" : "AAA");
        assertEquals(401, statusOf(get("/api/auth/me").with(bearer("garbage"))));
        assertEquals(401, statusOf(get("/api/auth/me").with(bearer(tampered))));
    }

    @Test
    void meWithExpiredTokenIs401() throws Exception {
        String secret = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";
        String expired = new JwtTokenProvider(secret, -60_000L).generateToken(
            new UsernamePasswordAuthenticationToken("taye", null, List.of()));
        assertEquals(401, statusOf(get("/api/auth/me").with(bearer(expired))));
    }
}
