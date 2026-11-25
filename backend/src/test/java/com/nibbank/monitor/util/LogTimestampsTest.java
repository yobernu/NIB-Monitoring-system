package com.nibbank.monitor.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class LogTimestampsTest {

    private static final ZoneId ADDIS = ZoneId.of("Africa/Addis_Ababa"); // UTC+3, no DST

    @Test
    void acceptsSpaceOrT_dotOrComma_andOneToNineFractionDigits() {
        LocalDateTime expected = LocalDateTime.of(2026, 7, 27, 10, 15, 30, 250_000_000);
        for (String raw : new String[] {"2026-07-27 10:15:30.250", "2026-07-27T10:15:30.25", "2026-07-27 10:15:30,250000",
                "[2026-07-27 10:15:30.250000000]"}) {
            assertEquals(expected, LogTimestamps.parse(raw, ADDIS, ADDIS).orElseThrow(), raw);
        }
        assertEquals(LocalDateTime.of(2026, 7, 27, 10, 15, 30), LogTimestamps.parse("2026-07-27 10:15:30", null, ADDIS).orElseThrow());
    }

    @Test
    void offsetsAreConvertedToTheApplicationZone() {
        assertEquals(LocalDateTime.of(2026, 7, 27, 13, 0), LogTimestamps.parse("2026-07-27T10:00:00Z", ADDIS, ADDIS).orElseThrow());
        assertEquals(LocalDateTime.of(2026, 7, 27, 10, 0), LogTimestamps.parse("2026-07-27T10:00:00+03:00", ADDIS, ADDIS).orElseThrow());
        assertEquals(LocalDateTime.of(2026, 7, 27, 12, 0), LogTimestamps.parse("2026-07-27 10:00:00+0100", ADDIS, ADDIS).orElseThrow());
    }

    @Test
    void zoneLessTimesAreReadInTheNodeZone() {
        assertEquals(LocalDateTime.of(2026, 7, 27, 13, 0),
            LogTimestamps.parse("2026-07-27 10:00:00", ZoneId.of("UTC"), ADDIS).orElseThrow(), "node logs in UTC");
        // DST gap in Europe/Paris (02:30 does not exist): shifted forward, not rejected or invented
        assertTrue(LogTimestamps.parse("2026-03-29 02:30:00", ZoneId.of("Europe/Paris"), ADDIS).isPresent());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not a time", "2026-13-01 10:00:00", "2026-02-30 10:00:00", "2026-07-27 25:00:00",
        "2026-07-27 10:00", "27/07/2026 10:00:00", "2026-07-27 10:00:00.1234567890", "2026-07-27 10:00:00 +3"})
    void invalidInputIsEmptyNeverNow(String raw) {
        assertTrue(LogTimestamps.parse(raw, ADDIS, ADDIS).isEmpty(), raw);
    }

    @Test
    void leadingTokenForEntryStarts() {
        assertEquals("2026-07-27 10:15:30.250", LogTimestamps.leadingToken("2026-07-27 10:15:30.250 | INFO | x").orElseThrow());
        assertEquals("2026-07-27 10:15:30,250", LogTimestamps.leadingToken("[2026-07-27 10:15:30,250] [ERROR] y").orElseThrow());
        assertTrue(LogTimestamps.leadingToken("   at System.Net.Http.Send()").isEmpty());
        assertTrue(LogTimestamps.parse(null, ADDIS, ADDIS).isEmpty());
    }
}
