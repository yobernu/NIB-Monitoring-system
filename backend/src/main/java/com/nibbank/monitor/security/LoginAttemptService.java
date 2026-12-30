package com.nibbank.monitor.security;

import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingKeys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Brute-force protection for the login endpoint.
 * <ul>
 *   <li>Per username: after {@code maxAttempts} failures inside the window the name is locked for {@code lockDuration}.</li>
 *   <li>Per client IP: a higher threshold throttles password-spraying across many usernames.</li>
 * </ul>
 * Only the failures are recorded; whether a key is locked is decided when it is <i>asked</i>, against the policy
 * in force at that moment. So tightening the limit on the settings page applies to attempts already made, and
 * relaxing it (or shortening the lockout) releases a lock that the old policy had imposed.
 * Tracking is keyed on the submitted username string whether or not the account exists, so lockout
 * responses cannot be used to enumerate valid usernames.
 * State is in-memory (single-node on-prem deployment); it resets on restart by design.
 */
@Service
public class LoginAttemptService {

    private static final int MAX_TRACKED_KEYS = 50_000;

    /** The policy is read per attempt, so a change on the settings page applies to the next sign-in. */
    private final IntSupplier maxAttemptsPerUser;
    private final IntSupplier maxAttemptsPerIp;
    private final Supplier<Duration> window;
    private final Supplier<Duration> lockDuration;
    private final Clock clock;
    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();

    @Autowired
    public LoginAttemptService(SettingsService settings) {
        this(() -> settings.integer(SettingKeys.LOGIN_MAX_ATTEMPTS_PER_USER),
            () -> settings.integer(SettingKeys.LOGIN_MAX_ATTEMPTS_PER_IP),
            () -> Duration.ofMinutes(settings.number(SettingKeys.LOGIN_WINDOW_MINUTES)),
            () -> Duration.ofMinutes(settings.number(SettingKeys.LOGIN_LOCK_MINUTES)),
            Clock.systemUTC());
    }

    /** Fixed policy (tests). */
    public LoginAttemptService(int maxAttemptsPerUser, int maxAttemptsPerIp, Duration window, Duration lockDuration, Clock clock) {
        this(() -> maxAttemptsPerUser, () -> maxAttemptsPerIp, () -> window, () -> lockDuration, clock);
    }

    private LoginAttemptService(IntSupplier maxAttemptsPerUser, IntSupplier maxAttemptsPerIp,
                                Supplier<Duration> window, Supplier<Duration> lockDuration, Clock clock) {
        this.maxAttemptsPerUser = maxAttemptsPerUser;
        this.maxAttemptsPerIp = maxAttemptsPerIp;
        this.window = window;
        this.lockDuration = lockDuration;
        this.clock = clock;
    }

    public boolean isBlocked(String username, String clientIp) {
        Instant now = clock.instant();
        return isLocked(userKey(username), threshold(maxAttemptsPerUser), now)
            || isLocked(ipKey(clientIp), threshold(maxAttemptsPerIp), now);
    }

    public void recordFailure(String username, String clientIp) {
        Instant now = clock.instant();
        register(userKey(username), threshold(maxAttemptsPerUser), now);
        register(ipKey(clientIp), threshold(maxAttemptsPerIp), now);
        evictIfOversized(now);
    }

    public void recordSuccess(String username) {
        attempts.remove(userKey(username));
    }

    /** Administrative unlock (e.g. after a password reset). Clears the username only, never an address. */
    public void reset(String username) {
        attempts.remove(userKey(username));
    }

    /** Whether this username is locked out right now, under the limits in force. */
    public boolean isLockedOut(String username) {
        return isLocked(userKey(username), threshold(maxAttemptsPerUser), clock.instant());
    }

    /**
     * Clears every recorded failure, for usernames <i>and</i> client addresses. The way back when a tight limit
     * has throttled an address that legitimate staff share, which no per-user unlock can release.
     *
     * @return how many tracked keys were cleared
     */
    public int clearAll() {
        int cleared = attempts.size();
        attempts.clear();
        return cleared;
    }

    private static int threshold(IntSupplier configured) {
        return Math.max(1, configured.getAsInt());
    }

    /** Locked while the recorded failures reach the current threshold and the lockout has not run out. */
    private boolean isLocked(String key, int threshold, Instant now) {
        Attempts a = attempts.get(key);
        return a != null && a.count >= threshold && lockHolds(a, now);
    }

    /** The lockout runs from the last failure, so a further attempt while locked extends it. */
    private boolean lockHolds(Attempts a, Instant now) {
        return now.isBefore(a.lastFailureAt.plus(lockDuration.get()));
    }

    private void register(String key, int threshold, Instant now) {
        attempts.compute(key, (k, a) -> {
            if (a == null || isSpent(a, threshold, now)) {
                a = new Attempts(now);
            }
            a.count++;
            a.lastFailureAt = now;
            return a;
        });
    }

    /** True when the entry no longer counts: its window has passed, or it was locked and the lockout has run out. */
    private boolean isSpent(Attempts a, int threshold, Instant now) {
        boolean windowOver = a.windowStart.plus(window.get()).isBefore(now);
        boolean lockRanOut = a.count >= threshold && !lockHolds(a, now);
        return windowOver || lockRanOut;
    }

    private void evictIfOversized(Instant now) {
        if (attempts.size() <= MAX_TRACKED_KEYS) {
            return;
        }
        Duration currentWindow = window.get();
        attempts.entrySet().removeIf(e -> {
            Attempts a = e.getValue();
            // Past its window and past the longest lockout it could still be serving, so no threshold can lock it
            return a.windowStart.plus(currentWindow).isBefore(now) && !lockHolds(a, now);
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
        private Instant lastFailureAt;

        private Attempts(Instant windowStart) {
            this.windowStart = windowStart;
            this.lastFailureAt = windowStart;
        }
    }
}
