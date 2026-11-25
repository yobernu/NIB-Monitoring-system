package com.nibbank.monitor.util;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Event timestamps from log lines (RAD FR-2.2: latency is derived from log timestamps only).
 * <p>
 * Accepted: {@code yyyy-MM-dd HH:mm:ss} with a space or {@code T}, an optional fraction of 1–9 digits after
 * {@code .} or {@code ,}, and an optional {@code Z} / {@code ±HH:MM} / {@code ±HHMM} offset; surrounding brackets are
 * ignored. A timestamp with an offset is converted to the application zone; one without is read in the node's
 * zone (or the application zone when the node has none) and converted. Anything else yields empty — never
 * "now", so an unparseable line is skipped and counted instead of being given an invented time.
 */
public final class LogTimestamps {

    /** A line that starts with a timestamp (optionally inside '['), for entry-start detection. */
    public static final Pattern LEADING = Pattern.compile("^\\[?(\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d{1,9})?(?:Z|[+-]\\d{2}:?\\d{2})?)\\]?");

    private static final Pattern FULL = Pattern.compile(
        "^(\\d{4}-\\d{2}-\\d{2})[ T](\\d{2}:\\d{2}:\\d{2})(?:[.,](\\d{1,9}))?\\s*(Z|[+-]\\d{2}:?\\d{2})?$");

    private LogTimestamps() {
    }

    public static Optional<LocalDateTime> parse(String raw, ZoneId sourceZone, ZoneId targetZone) {
        if (raw == null) {
            return Optional.empty();
        }
        String text = raw.trim();
        if (text.startsWith("[") && text.endsWith("]")) {
            text = text.substring(1, text.length() - 1).trim();
        }
        Matcher m = FULL.matcher(text);
        if (!m.matches()) {
            return Optional.empty();
        }
        try {
            LocalDateTime local = LocalDateTime.of(LocalDate.parse(m.group(1)), LocalTime.parse(m.group(2)));
            if (m.group(3) != null) {
                String fraction = (m.group(3) + "000000000").substring(0, 9);
                local = local.withNano(Integer.parseInt(fraction));
            }
            if (m.group(4) != null) {
                String offset = m.group(4);
                ZoneOffset zoneOffset = "Z".equals(offset) ? ZoneOffset.UTC
                    : ZoneOffset.of(offset.length() == 5 ? offset.substring(0, 3) + ":" + offset.substring(3) : offset);
                return Optional.of(OffsetDateTime.of(local, zoneOffset).atZoneSameInstant(targetZone).toLocalDateTime());
            }
            ZoneId from = sourceZone == null ? targetZone : sourceZone;
            return Optional.of(ZonedDateTime.of(local, from).withZoneSameInstant(targetZone).toLocalDateTime());
        } catch (DateTimeException | NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** The timestamp token at the start of a line, if any (without brackets). */
    public static Optional<String> leadingToken(String line) {
        if (line == null) {
            return Optional.empty();
        }
        Matcher m = LEADING.matcher(line);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }
}
