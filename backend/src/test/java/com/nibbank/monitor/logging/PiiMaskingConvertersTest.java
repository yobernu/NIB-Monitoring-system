package com.nibbank.monitor.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Defence in depth: customer phone/account numbers never reach a log file, even inside exceptions. */
class PiiMaskingConvertersTest {

    private final LoggerContext context = new LoggerContext();

    private LoggingEvent event(String message, Object[] args, Throwable t) {
        LoggingEvent e = new LoggingEvent("test", context.getLogger("test"), Level.WARN, message, t, args);
        return e;
    }

    @Test
    @DisplayName("Messages and their arguments are masked")
    void messageIsMasked() {
        PiiMaskingConverter c = new PiiMaskingConverter();
        String out = c.convert(event("Skipping line for {} / {}: {}", new Object[] {"+251911223344", "700012345678", "TX-1"}, null));
        assertFalse(out.contains("+251911223344") || out.contains("700012345678"), out);
        assertTrue(out.contains("TX-1"), "non-PII identifiers stay readable");
        assertTrue(out.contains("****"), out);
    }

    @Test
    @DisplayName("Exception messages in stack traces are masked")
    void throwableIsMasked() {
        PiiMaskingThrowableConverter c = new PiiMaskingThrowableConverter();
        c.setContext(context);
        c.start();
        String out = c.convert(event("failed", null, new IllegalStateException("Data too long for account 700012345678, phone 0911223344")));
        assertTrue(out.contains("IllegalStateException"), out);
        assertFalse(out.contains("700012345678") || out.contains("0911223344"), out);
    }
}
