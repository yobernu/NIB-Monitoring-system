package com.nibbank.monitor.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The scheduled entry points themselves (as the scheduler calls them) run their database work in a transaction:
 * calling a bean's own @Transactional method from inside the bean bypasses Spring's proxy.
 */
class ScheduledJobsTest extends AbstractIntegrationTest {

    @Autowired NodeStatusService nodeStatus;
    @Autowired TraceTimeoutService timeouts;
    @Autowired ServerStatsReconciler reconciler;
    @Autowired ServerNodeRepository nodes;

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private final List<Class<?>> watched = List.of(NodeStatusService.class, TraceTimeoutService.class, ServerStatsReconciler.class);

    @BeforeEach
    void capture() {
        appender.start();
        watched.forEach(c -> ((Logger) LoggerFactory.getLogger(c)).addAppender(appender));
    }

    @AfterEach
    void release() {
        watched.forEach(c -> ((Logger) LoggerFactory.getLogger(c)).detachAppender(appender));
        ServerNode n = nodes.findByName("nib-superapp-srv01").orElseThrow();
        n.setStatus("ONLINE");
        n.setStatusSource("MANUAL");
        nodes.save(n);
    }

    private void assertNoErrorsOrWarnings() {
        assertEquals(List.of(), appender.list.stream().filter(e -> e.getLevel().isGreaterOrEqual(Level.WARN))
            .map(ILoggingEvent::getFormattedMessage).toList());
    }

    @Test
    @DisplayName("Node auto-recovery runs from the scheduler")
    void nodeRecovery() {
        jdbc.update("UPDATE servers SET status = 'DEGRADED', status_source = 'AUTO', last_live_critical_at = ? WHERE name = 'nib-superapp-srv01'",
            LocalDateTime.now().minusHours(2));
        nodeStatus.scheduled();
        assertNoErrorsOrWarnings();
        assertEquals("ONLINE", nodes.findByName("nib-superapp-srv01").orElseThrow().getStatus());
    }

    @Test
    @DisplayName("Transaction time-out runs from the scheduler")
    void transactionTimeout() {
        ingestPipe("2026-10-01 10:00:00.000 | INFO | nib-superapp-srv01 | TransferService | TX-SCHED-1 | - | - | 1.00 | started", true);
        jdbc.update("UPDATE transaction_traces SET updated_at = ? WHERE transaction_id = 'TX-SCHED-1'", LocalDateTime.now().minusHours(1));
        timeouts.scheduled();
        assertNoErrorsOrWarnings();
        assertEquals("TIMED_OUT", traceRepo.findByTransactionId("TX-SCHED-1").orElseThrow().getStatus());
    }

    @Test
    @DisplayName("Node counter reconciliation runs from the scheduler")
    void counterReconciliation() {
        ingestPipe("2026-10-01 10:00:00.000 | INFO | nib-superapp-srv01 | TransferService | TX-SCHED-2 | - | - | 1.00 | one", true);
        jdbc.update("UPDATE servers SET total_log_count = 999 WHERE name = 'nib-superapp-srv01'");
        reconciler.scheduledReconcile();
        assertNoErrorsOrWarnings();
        assertEquals(logRepo.count(), nodes.findByName("nib-superapp-srv01").orElseThrow().getTotalLogCount());
    }
}
