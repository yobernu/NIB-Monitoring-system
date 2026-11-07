package com.nibbank.monitor.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** NFR-1.2 — stateless JWT authentication (HMAC-SHA384, 24h). */
class JwtTokenProviderTest {

    private static final String SECRET = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";
    private static final long DAY_MS = 86_400_000L;

    private final JwtTokenProvider provider = new JwtTokenProvider(SECRET, DAY_MS);

    private Authentication auth(String user, String... authorities) {
        return new UsernamePasswordAuthenticationToken(user, null,
            java.util.Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
    }

    private String headerOf(String token) {
        return new String(Base64.getUrlDecoder().decode(token.split("\\.")[0]), StandardCharsets.UTF_8);
    }

    @Test
    void generatedTokenIsValidAndCarriesIdentityClaims() {
        String token = provider.generateToken(auth("hilwa", "ROLE_AUDITOR", "PII_DECRYPT"));

        assertTrue(provider.validateToken(token));
        assertEquals("hilwa", provider.getUsernameFromToken(token));
        var claims = provider.parse(token).orElseThrow();
        assertEquals("nib-monitor", claims.getIssuer());
        assertNotNull(claims.getId(), "jti must be present");
        assertNotNull(claims.getIssuedAt());
    }

    @Test
    @DisplayName("Security: tokens carry no authorities — permissions are resolved server-side per request")
    void tokenDoesNotCarryAuthorities() {
        String token = provider.generateToken(auth("tiruwork", "ROLE_ADMIN", "PII_DECRYPT"));
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        assertFalse(payload.contains("ROLE_ADMIN"));
        assertFalse(payload.contains("authorities"));
    }

    @Test
    void tokenFromAnotherIssuerIsRejected() {
        String foreign = new JwtTokenProvider(SECRET, DAY_MS, "some-other-service").generateToken(auth("tiruwork"));
        assertFalse(provider.validateToken(foreign));
    }

    @Test
    @DisplayName("Startup fails on a missing, non-Base64 or too-short (< 384-bit) secret")
    void weakSecretsAreRejected() {
        assertThrows(IllegalStateException.class, () -> new JwtTokenProvider("", DAY_MS));
        assertThrows(IllegalStateException.class, () -> new JwtTokenProvider("not base64 !!!", DAY_MS));
        assertThrows(IllegalStateException.class, () -> new JwtTokenProvider(Base64.getEncoder().encodeToString(new byte[32]), DAY_MS));
    }

    @Test
    @DisplayName("Signed with HMAC-SHA384 as stated in NFR-1.2")
    void usesHs384() {
        String token = provider.generateToken(auth("taye"));
        assertTrue(headerOf(token).contains("\"HS384\""), "header was: " + headerOf(token));
    }

    @Test
    @DisplayName("Expiry is 24h from issue")
    void expiresIn24Hours() {
        String token = provider.generateToken(auth("taye"));
        var claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(io.jsonwebtoken.io.Decoders.BASE64.decode(SECRET)))
            .build().parseSignedClaims(token).getPayload();
        long ttl = claims.getExpiration().getTime() - claims.getIssuedAt().getTime();
        assertEquals(DAY_MS, ttl);
    }

    @Test
    void expiredTokenIsRejected() {
        JwtTokenProvider shortLived = new JwtTokenProvider(SECRET, -1_000L);
        String token = shortLived.generateToken(auth("emeliya"));
        assertFalse(provider.validateToken(token));
    }

    @Test
    void tokenSignedWithAnotherKeyIsRejected() {
        String otherSecret = Base64.getEncoder().encodeToString("another-secret-key-that-is-long-enough-for-hs384!!".getBytes());
        String foreign = new JwtTokenProvider(otherSecret, DAY_MS).generateToken(auth("tiruwork", "ROLE_ADMIN"));
        assertFalse(provider.validateToken(foreign));
    }

    @Test
    @DisplayName("Payload tampering (privilege escalation attempt) breaks the signature")
    void tamperedPayloadIsRejected() {
        String token = provider.generateToken(auth("taye", "ROLE_SUPPORT"));
        String[] parts = token.split("\\.");
        String original = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        // Identity is the only claim that grants anything: try to impersonate the administrator
        String payload = original.replace("\"sub\":\"taye\"", "\"sub\":\"tiruwork\"");
        assertNotEquals(original, payload, "test precondition: payload was actually modified");
        String forged = parts[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + "." + parts[2];
        assertFalse(provider.validateToken(forged));
    }

    @Test
    @DisplayName("Unsigned alg=none token is rejected")
    void unsignedTokenIsRejected() {
        String unsigned = Jwts.builder().subject("tiruwork").claim("authorities", List.of("ROLE_ADMIN"))
            .issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + DAY_MS)).compact();
        assertFalse(provider.validateToken(unsigned));
    }

    @Test
    @DisplayName("Non-canonical encodings are rejected (trailing characters, padding, whitespace, oversized)")
    void nonCanonicalTokensAreRejected() {
        String token = provider.generateToken(auth("taye"));
        assertTrue(provider.validateToken(token));
        assertFalse(provider.validateToken(token + "x"));
        assertFalse(provider.validateToken(token + "="));
        assertFalse(provider.validateToken(" " + token));
        assertFalse(provider.validateToken(token + "." + token));
        assertFalse(provider.validateToken("a".repeat(5000)));
    }

    @Test
    void garbageIsRejected() {
        assertFalse(provider.validateToken(""));
        assertFalse(provider.validateToken("abc.def.ghi"));
        assertFalse(provider.validateToken("not-a-jwt"));
    }
}
