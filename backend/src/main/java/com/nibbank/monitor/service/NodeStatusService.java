package com.nibbank.monitor.service;

import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.settings.SettingKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.function.IntSupplier;

/**
 * A node degraded automatically (by a live CRITICAL entry) returns to ONLINE once it has produced no live CRITICAL
 * entry for the configured quiet period (settings page, "Node auto-recovery"). A status set by an operator is
 * never changed here.
 */
@Service
public class NodeStatusService {

    private static final Logger log = LoggerFactory.getLogger(NodeStatusService.class);

    private final ServerNodeRepository nodes;
    private final Clock clock;
    private final IntSupplier quietMinutes;
    private final TransactionTemplate tx;

    @Autowired
    public NodeStatusService(ServerNodeRepository nodes, Clock clock, SettingsService settings, TransactionTemplate tx) {
        this(nodes, clock, () -> settings.integer(SettingKeys.NODE_RECOVERY_QUIET_MINUTES), tx);
    }

    /** Fixed quiet period (tests). */
    public NodeStatusService(ServerNodeRepository nodes, Clock clock, int quietMinutes, TransactionTemplate tx) {
        this(nodes, clock, () -> quietMinutes, tx);
    }

    private NodeStatusService(ServerNodeRepository nodes, Clock clock, IntSupplier quietMinutes, TransactionTemplate tx) {
        this.nodes = nodes;
        this.clock = clock;
        this.quietMinutes = quietMinutes;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${nib.nodes.recovery-check-ms:60000}", initialDelayString = "${nib.nodes.recovery-initial-delay-ms:50000}")
    public void scheduled() {
        try {
            // explicit transaction: a call to this bean's own @Transactional method would bypass the proxy
            Integer n = tx.execute(status -> recover());
            if (n != null && n > 0) {
                log.info("{} automatically degraded node(s) returned to ONLINE after {} quiet minutes",
                    n, quietMinutes.getAsInt());
            }
        } catch (Exception e) {
            log.error("Node auto-recovery check failed", e);
        }
    }

    @Transactional
    public int recover() {
        int quiet = quietMinutes.getAsInt();
        if (quiet <= 0) {
            return 0;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        return nodes.recoverAutoDegraded(now.minusMinutes(quiet), now);
    }
}
