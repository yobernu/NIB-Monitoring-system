package com.nibbank.monitor.service;

import com.nibbank.monitor.repository.ServerNodeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    public NodeStatusService(ServerNodeRepository nodes, Clock clock,
                             @Value("${nib.nodes.recovery-quiet-minutes:30}") int quietMinutes) {
        this.nodes = nodes;
        this.clock = clock;
        this.quietMinutes = quietMinutes;
    }

    @Scheduled(fixedDelayString = "${nib.nodes.recovery-check-ms:60000}", initialDelayString = "${nib.nodes.recovery-initial-delay-ms:50000}")
    public void scheduled() {
        try {
            int n = recover();
            if (n > 0) {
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
