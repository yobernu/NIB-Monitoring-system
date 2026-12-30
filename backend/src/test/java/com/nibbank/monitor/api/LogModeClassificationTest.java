package com.nibbank.monitor.api;

import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingKeys;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FR-3.3 Online / History. An entry is stored as live when it is no older than the <i>Live window</i> plus the
 * node's expected delivery interval at the moment its file arrived — the rule the alert pipeline already used.
 * So what the mode says is how the entry reached the monitor: as it happened, or back-filled from an archive.
 */
class LogModeClassificationTest extends AbstractIntegrationTest {

    private static final DateTimeFormatter PIPE_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    @Autowired SettingsService settings;
    @Autowired Clock clock;

    /**
     * The settings live in the database and outlive one test class, so the window is set here and put back to the
     * value application-test.yml seeds — 0, "treat every entry as live", which the fixtures of every other test
     * class rely on because they are dated 2026-10-01.
     */
    @BeforeEach
    void useTheDefaultWindow() {
        settings.update(Map.of(SettingKeys.ALERTS_LIVE_WINDOW_MINUTES, "15"), "SYSTEM");
    }

    @AfterEach
    void restoreTheTestWindow() {
        settings.update(Map.of(SettingKeys.ALERTS_LIVE_WINDOW_MINUTES, "0"), "SYSTEM");
    }

    @Test
    @DisplayName("A window of 0 treats every entry as live, however old it is")
    void aZeroWindowMakesEverythingLive() {
        settings.update(Map.of(SettingKeys.ALERTS_LIVE_WINDOW_MINUTES, "0"), "SYSTEM");
        assertTrue(ingestAt(LocalDateTime.now(clock).minusYears(1), "TX-MODE-0").getIsOnline());
    }

    /** One SuperApp line with the given time stamp, ingested the way the watcher ingests a delivery. */
    private LogEntry ingestAt(LocalDateTime timestamp, String transactionId) {
        return ingestPipe(PIPE_TS.format(timestamp) + " | INFO | nib-superapp-srv01 | TransferService | "
            + transactionId + " | +251911223344 | 700012345678 | 10.00 | Transfer", true);
    }

    @Test
    @DisplayName("An entry that arrives while it is happening is live")
    void recentEntriesAreOnline() {
        LogEntry e = ingestAt(LocalDateTime.now(clock).minusMinutes(1), "TX-MODE-1");
        assertTrue(e.getIsOnline(), "a minute old, well inside the 15 minute live window");
    }

    @Test
    @DisplayName("An entry that was already old when its file arrived is history, through the same code path")
    void backFilledEntriesAreHistory() {
        LogEntry e = ingestAt(LocalDateTime.now(clock).minusDays(3), "TX-MODE-2");
        assertFalse(e.getIsOnline(), "three days old on arrival: an archive, not telemetry");
    }

    @Test
    @DisplayName("One delivery can hold both: the tail of today's file is live, the start of it is not")
    void oneFileCanHoldBoth() {
        LocalDateTime now = LocalDateTime.now(clock);
        assertFalse(ingestAt(now.minusHours(6), "TX-MODE-3").getIsOnline());
        assertTrue(ingestAt(now.minusSeconds(30), "TX-MODE-4").getIsOnline());
    }

    @Test
    @DisplayName("The Live window setting decides where the line is drawn")
    void theLiveWindowSettingGoverns() {
        settings.update(Map.of(SettingKeys.ALERTS_LIVE_WINDOW_MINUTES, "1440"), "SYSTEM");
        assertTrue(ingestAt(LocalDateTime.now(clock).minusHours(6), "TX-MODE-5").getIsOnline(),
            "six hours is inside a day-long window");

        settings.update(Map.of(SettingKeys.ALERTS_LIVE_WINDOW_MINUTES, "1"), "SYSTEM");
        assertFalse(ingestAt(LocalDateTime.now(clock).minusMinutes(10), "TX-MODE-6").getIsOnline(),
            "ten minutes is outside a one minute window");
    }

    @Test
    @DisplayName("The History mode of the Logs page returns exactly the back-filled entries")
    void historyModeReturnsTheArchive() throws Exception {
        ingestAt(LocalDateTime.now(clock).minusMinutes(2), "TX-MODE-7");
        ingestAt(LocalDateTime.now(clock).minusDays(2), "TX-MODE-8");

        assertEquals(java.util.List.of("TX-MODE-7"), transactionIdsIn("?isOnline=true"));
        assertEquals(java.util.List.of("TX-MODE-8"), transactionIdsIn("?isOnline=false"));
    }

    private java.util.List<String> transactionIdsIn(String query) throws Exception {
        var body = body(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .get("/api/logs" + query).with(as("emeliya"))).andReturn());
        java.util.List<String> ids = new java.util.ArrayList<>();
        body.get("logs").forEach(n -> ids.add(n.get("transactionId").asText()));
        return ids;
    }
}
