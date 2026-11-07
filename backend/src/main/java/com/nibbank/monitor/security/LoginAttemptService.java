package com.nibbank.monitor.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Brute-force protection for the login endpoint.
 * <ul>
 *   <li>Per username: after {@code maxAttempts} failures inside the window the name is locked for {@code lockDuration}.</li>
 *   <li>Per client IP: a higher threshold throttles password-spraying across many usernames.</li>
 * </ul>
 * Tracking is keyed on the submitted username string whether or not the account exists, so lockout
 * responses cannot be used to enumerate valid usernames.
 * State is in-memory (single-node on-prem deployment); it resets on restart by design.
 */
@Service
public class LoginAttemptService {

    private static final int MAX_TRACKED_KEYS = 50_000;

    private final int maxAttemptsPerUser;
    private final int maxAttemptsPerIp;
    private final Duration window;
    private final Duration lockDuration;
    private final Clock clock;
    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();

    @Autowired
    public LoginAttemptService(
            @Value("${nib.security.login.max-attempts-per-user:5}") int maxAttemptsPerUser,
            @Value("${nib.security.login.max-attempts-per-ip:50}") int maxAttemptsPerIp,
            @Value("${nib.security.login.window-minutes:15}") long windowMinutes,
            @Value("${nib.security.login.lock-minutes:15}") long lockMinutes) {
        this(maxAttemptsPerUser, maxAttemptsPerIp, Duration.ofMinutes(windowMinutes), Duration.ofMinutes(lockMinutes), Clock.systemUTC());
    }

    public LoginAttemptService(int maxAttemptsPerUser, int maxAttemptsPerIp, Duration window, Duration lockDuration, Clock clock) {
        this.maxAttemptsPerUser = maxAttemptsPerUser;
        this.maxAttemptsPerIp = maxAttemptsPerIp;
        this.window = window;
        this.lockDuration = lockDuration;
        this.clock = clock;
    }

    public boolean isBlocked(String username, String clientIp) {
        Instant now = clock.instant();
        return isLocked(userKey(username), now) || isLocked(ipKey(clientIp), now);
    }

    public void recordFailure(String username, String clientIp) {
        Instant now = clock.instant();
        register(userKey(username), maxAttemptsPerUser, now);
        register(ipKey(clientIp), maxAttemptsPerIp, now);
        evictIfOversized(now);
    }

    public void recordSuccess(String username) {
        attempts.remove(userKey(username));
    }

    /** Administrative unlock (e.g. after a password reset). */
    public void reset(String username) {
        attempts.remove(userKey(username));
    }

    private boolean isLocked(String key, Instant now) {
        Attempts a = attempts.get(key);
        return a != null && a.lockedUntil != null && now.isBefore(a.lockedUntil);
    }

    private void register(String key, int threshold, Instant now) {
        attempts.compute(key, (k, a) -> {
            if (a == null || a.windowStart.plus(window).isBefore(now)
                || (a.lockedUntil != null && !now.isBefore(a.lockedUntil))) {
                a = new Attempts(now);
            }
            a.count++;
            if (a.count >= threshold) {
                a.lockedUntil = now.plus(lockDuration);
            }
            return a;
        });
    }

    private void evictIfOversized(Instant now) {
        if (attempts.size() <= MAX_TRACKED_KEYS) {
            return;
        }
        attempts.entrySet().removeIf(e -> {
            Attempts a = e.getValue();
            boolean windowOver = a.windowStart.plus(window).isBefore(now);
            boolean lockOver = a.lockedUntil == null || !now.isBefore(a.lockedUntil);
            return windowOver && lockOver;
        });
    }

    private static String userKey(String username) {
        return "u:" + (username == null ? "" : username.trim().toLowerCase(Locale.ROOT));
    }

    private static String ipKey(String ip) {
        return "ip:" + (ip == null ? "unknown" : ip);
    }

    private static final class Attempts {
        private final Instant windowStart;
        private int count;
        private Instant lockedUntil;

        private Attempts(Instant windowStart) {
            this.windowStart = windowStart;
        }
    }
}
