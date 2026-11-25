package com.nibbank.monitor.service;

import com.nibbank.monitor.repository.ServerNodeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * A node degraded automatically (by a live CRITICAL entry) returns to ONLINE once it has produced no live CRITICAL
 * entry for {@code nib.nodes.recovery-quiet-minutes}. A status set by an operator is never changed here.
 */
@Service
public class NodeStatusService {

    private static final Logger log = LoggerFactory.getLogger(NodeStatusService.class);

    private final ServerNodeRepository nodes;
    private final Clock clock;
    private final int quietMinutes;
    private final TransactionTemplate tx;

    public NodeStatusService(ServerNodeRepository nodes, Clock clock,
                             @Value("${nib.nodes.recovery-quiet-minutes:30}") int quietMinutes, TransactionTemplate tx) {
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
                log.info("{} automatically degraded node(s) returned to ONLINE after {} quiet minutes", n, quietMinutes);
            }
        } catch (Exception e) {
            log.error("Node auto-recovery check failed", e);
        }
    }

    @Transactional
    public int recover() {
        if (quietMinutes <= 0) {
            return 0;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        return nodes.recoverAutoDegraded(now.minusMinutes(quietMinutes), now);
    }
}
