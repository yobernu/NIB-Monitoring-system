package com.nibbank.monitor.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class LoginAttemptServiceTest {

    /** Mutable clock for deterministic time travel. */
    static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-11-06T10:00:00Z");
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
        void advance(Duration d) { now = now.plus(d); }
    }

    private final TestClock clock = new TestClock();
    private final LoginAttemptService service = new LoginAttemptService(5, 20, Duration.ofMinutes(15), Duration.ofMinutes(15), clock);

    @Test
    void locksAfterThresholdAndUnlocksAfterDuration() {
        for (int i = 0; i < 4; i++) service.recordFailure("emeliya", "10.0.0.1");
        assertFalse(service.isBlocked("emeliya", "10.0.0.1"));
        service.recordFailure("emeliya", "10.0.0.1");
        assertTrue(service.isBlocked("emeliya", "10.0.0.1"));
        assertTrue(service.isBlocked("EMELIYA  ", "10.0.0.9"), "username key is case/space-insensitive and IP-independent");

        clock.advance(Duration.ofMinutes(15).plusSeconds(1));
        assertFalse(service.isBlocked("emeliya", "10.0.0.1"));
    }

    @Test
    void failuresOutsideTheWindowDoNotAccumulate() {
        for (int i = 0; i < 4; i++) service.recordFailure("taye", "10.0.0.2");
        clock.advance(Duration.ofMinutes(16));
        service.recordFailure("taye", "10.0.0.2");
        assertFalse(service.isBlocked("taye", "10.0.0.2"));
    }

    @Test
    void successResetsTheUsernameCounter() {
        for (int i = 0; i < 4; i++) service.recordFailure("hilwa", "10.0.0.3");
        service.recordSuccess("hilwa");
        service.recordFailure("hilwa", "10.0.0.3");
        assertFalse(service.isBlocked("hilwa", "10.0.0.3"));
    }

    @Test
    void passwordSprayingIsThrottledPerIp() {
        for (int i = 0; i < 20; i++) service.recordFailure("user" + i, "10.9.9.9");
        assertTrue(service.isBlocked("brand-new-user", "10.9.9.9"));
        assertFalse(service.isBlocked("brand-new-user", "10.9.9.10"));
    }

    @Test
    void adminResetUnlocks() {
        for (int i = 0; i < 5; i++) service.recordFailure("qa", "10.0.0.4");
        service.reset("qa");
        assertFalse(service.isBlocked("qa", "10.0.0.5"));
    }
}
