package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.TreeMap;

/**
 * Periodic aggregate for the per-node counters shown on the dashboard. Ingestion increments the counters
 * atomically per chunk; this job re-bases them on the rows actually stored (after retention purges or manual
 * clean-up) with one grouped, non-locking read, then a short update per node.
 */
@Component
public class ServerStatsReconciler {

    private static final Logger log = LoggerFactory.getLogger(ServerStatsReconciler.class);

    private final LogEntryRepository logRepository;
    private final ServerNodeRepository serverRepository;
    private final org.springframework.transaction.support.TransactionTemplate tx;

    public ServerStatsReconciler(LogEntryRepository logRepository, ServerNodeRepository serverRepository,
                                 org.springframework.transaction.support.TransactionTemplate tx) {
        this.logRepository = logRepository;
        this.serverRepository = serverRepository;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${nib.stats.reconcile-interval-ms:600000}",
               initialDelayString = "${nib.stats.reconcile-initial-delay-ms:60000}")
    public void scheduledReconcile() {
        try {
            // explicit transaction: a call to this bean's own @Transactional method would bypass the proxy
            tx.execute(status -> reconcile());
        } catch (RuntimeException e) {
            log.warn("Server counter reconciliation failed: {}", e.getMessage());
        }
    }

    @Transactional
    public int reconcile() {
        Map<String, long[]> counts = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Object[] row : logRepository.countTotalsAndErrorsByServer()) {
            counts.put((String) row[0], new long[] {((Number) row[1]).longValue(), row[2] == null ? 0 : ((Number) row[2]).longValue()});
        }
        int changed = 0;
        for (ServerNode node : serverRepository.findAll()) {
            long[] c = counts.getOrDefault(node.getName(), new long[2]);
            if (node.getTotalLogCount() == null || node.getTotalLogCount() != c[0]
                || node.getErrorLogCount() == null || node.getErrorLogCount() != c[1]) {
                serverRepository.setCounters(node.getName(), c[0], c[1]);
                changed++;
            }
        }
        if (changed > 0) {
            log.info("Reconciled log counters of {} server node(s)", changed);
        }
        return changed;
    }
}
