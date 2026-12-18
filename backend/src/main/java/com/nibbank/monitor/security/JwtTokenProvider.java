package com.nibbank.monitor.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Issues and verifies stateless access tokens (NFR-1.2): HMAC-SHA384, fixed issuer, unique id.
 * <p>
 * Tokens carry identity only (subject, issued-at, expiry). Roles and permissions are resolved from the
 * database on every request, so role changes and account disablement take effect immediately and a
 * token can never grant more than the account currently has.
 */
@Component
public class JwtTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(JwtTokenProvider.class);
    public static final String DEFAULT_ISSUER = "nib-monitor";
    private static final String ALGORITHM = "HS384";
    private static final int MIN_KEY_BYTES = 48; // 384 bits for HS384
    /** Canonical compact JWS for HS384: header.payload.signature with a 48-byte (64 base64url chars) signature. */
    private static final java.util.regex.Pattern CANONICAL_HS384 =
        java.util.regex.Pattern.compile("^[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]{64}$");

    private final SecretKey key;
    /** Read when a token is issued, so a change to the session length applies to the next sign-in. */
    private final LongSupplier expirationMs;
    private final String issuer;

    /**
     * The signing key stays a deployment secret ({@code NIB_JWT_SECRET}); only the session length is editable
     * on the settings page.
     */
    @Autowired
    public JwtTokenProvider(@Value("${nib.security.jwt.secret}") String secret,
                            SettingsService settings,
                            @Value("${nib.security.jwt.issuer:" + DEFAULT_ISSUER + "}") String issuer) {
        this(secret, () -> settings.number(SettingKeys.JWT_EXPIRATION_MS), issuer);
    }

    /** Fixed expiry (tests). */
    public JwtTokenProvider(String secret, long expirationMs, String issuer) {
        this(secret, () -> expirationMs, issuer);
    }

    private JwtTokenProvider(String secret, LongSupplier expirationMs, String issuer) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("nib.security.jwt.secret (NIB_JWT_SECRET) must be configured");
        }
        byte[] keyBytes;
        try {
            keyBytes = Decoders.BASE64.decode(secret.trim());
        } catch (RuntimeException e) {
            throw new IllegalStateException("nib.security.jwt.secret (NIB_JWT_SECRET) must be Base64-encoded", e);
        }
        if (keyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("nib.security.jwt.secret (NIB_JWT_SECRET) must decode to at least "
                + MIN_KEY_BYTES + " bytes (384 bits) for HS384");
        }
        this.key = Keys.hmacShaKeyFor(keyBytes);
        this.expirationMs = expirationMs;
        this.issuer = issuer;
    }

    public JwtTokenProvider(String secret, long expirationMs) {
        this(secret, expirationMs, DEFAULT_ISSUER);
    }

    public String generateToken(Authentication authentication) {
        return generateToken(authentication.getName());
    }

    public String generateToken(String username) {
        Date now = new Date();
        return Jwts.builder()
            .id(UUID.randomUUID().toString())
            .issuer(issuer)
            .subject(username)
            .issuedAt(now)
            .expiration(new Date(now.getTime() + expirationMs.getAsLong()))
            .signWith(key, Jwts.SIG.HS384)
            .compact();
    }

    /** Verifies signature, algorithm, issuer and expiry. Empty when the token is not acceptable. */
    public Optional<Claims> parse(String token) {
        if (token == null || token.length() > 4096 || !CANONICAL_HS384.matcher(token).matches()) {
            return Optional.empty(); // reject non-canonical encodings (e.g. trailing bytes the decoder would ignore)
        }
        try {
            Jws<Claims> jws = Jwts.parser().verifyWith(key).requireIssuer(issuer).build().parseSignedClaims(token);
            if (!ALGORITHM.equals(jws.getHeader().getAlgorithm())) {
                return Optional.empty();
            }
            Claims claims = jws.getPayload();
            if (claims.getSubject() == null || claims.getSubject().isBlank() || claims.getIssuedAt() == null) {
                return Optional.empty();
            }
            return Optional.of(claims);
        } catch (JwtException | IllegalArgumentException e) {
            log.debug("Rejected JWT: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public boolean validateToken(String token) {
        return parse(token).isPresent();
    }

    public String getUsernameFromToken(String token) {
        return parse(token).map(Claims::getSubject).orElse(null);
    }
}
