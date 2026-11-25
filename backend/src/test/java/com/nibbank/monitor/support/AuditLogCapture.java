package com.nibbank.monitor.support;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;

/**
 * Captures SECURITY_AUDIT events for the duration of a test (try-with-resources). The test profile logs the
 * audit logger at WARN, so the level is raised to INFO while capturing and restored afterwards.
 */
public final class AuditLogCapture implements AutoCloseable {

    private final Logger logger = (Logger) LoggerFactory.getLogger("SECURITY_AUDIT");
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final Level previous;

    private AuditLogCapture() {
        previous = logger.getLevel();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.INFO);
    }

    public static AuditLogCapture start() {
        return new AuditLogCapture();
    }

    /** Fully formatted audit messages, in order. */
    public List<String> messages() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    /** The first message for an event name (e.g. "ROLE_CREATED"). */
    public Optional<String> event(String name) {
        return messages().stream().filter(m -> m.startsWith(name + " ")).findFirst();
    }

    @Override
    public void close() {
        logger.detachAppender(appender);
        logger.setLevel(previous);
        appender.stop();
    }
}
