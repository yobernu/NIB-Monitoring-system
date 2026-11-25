package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.repository.TransactionTraceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A transaction that stays IN_PROGRESS — no final code and no terminal hop — while nothing new has arrived for it
 * for {@code nib.transactions.timeout-minutes} (by arrival time, so back-filled files get the same grace period)
 * becomes TIMED_OUT, with one de-duplicated alert per node where such transactions were last seen. The status is reversible: when more hops of
 * the transaction arrive later, correlation re-evaluates it.
 */
@Service
public class TraceTimeoutService {

    private static final Logger log = LoggerFactory.getLogger(TraceTimeoutService.class);
    static final int BATCH = 1000;
    static final String RULE_KEY = "TIMEOUT";

    private final TransactionTraceRepository traces;
    private final RuleAlertPublisher alerts;
    private final Clock clock;
    private final int timeoutMinutes;
    private TransactionTemplate tx;

    public TraceTimeoutService(TransactionTraceRepository traces, RuleAlertPublisher alerts, Clock clock,
                               @Value("${nib.transactions.timeout-minutes:15}") int timeoutMinutes) {
        this.traces = traces;
        this.alerts = alerts;
        this.clock = clock;
        this.timeoutMinutes = timeoutMinutes;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setTransactionTemplate(TransactionTemplate tx) {
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${nib.transactions.timeout-check-ms:60000}",
               initialDelayString = "${nib.transactions.timeout-initial-delay-ms:45000}")
    public void scheduled() {
        try {
            // explicit transaction: a call to this bean's own @Transactional method would bypass the proxy
            Integer n = tx.execute(status -> markTimedOut());
            if (n != null && n > 0) {
                log.info("{} transaction(s) marked TIMED_OUT", n);
            }
        } catch (Exception e) {
            log.error("Transaction time-out check failed", e);
        }
    }

    /** One pass (at most {@value #BATCH} transactions). Returns how many were marked TIMED_OUT. */
    @Transactional
    public int markTimedOut() {
        if (timeoutMinutes <= 0) {
            return 0;
        }
        LocalDateTime cutoff = LocalDateTime.now(clock).minusMinutes(timeoutMinutes);
        List<String> ids = traces.findTimeoutCandidates(cutoff, PageRequest.of(0, BATCH));
        if (ids.isEmpty()) {
            return 0;
        }
        String reason = "No final status received within " + timeoutMinutes + " minutes.";
        int marked = traces.markTimedOut(ids, cutoff, reason);
        if (marked > 0) {
            raiseAlerts(ids);
        }
        return marked;
    }

    /** One de-duplicated alert per node where the timed-out transactions were last seen. */
    private void raiseAlerts(List<String> ids) {
        Map<String, List<String>> byNode = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (TransactionTrace t : traces.findAllWithHopsByTransactionIdIn(ids)) {
            if (!TraceStatusEvaluator.TIMED_OUT.equals(t.getStatus())) {
                continue;
            }
            t.getHops().stream()
                .max(Comparator.comparing((TransactionHop h) -> h.getResponseTimestamp() != null ? h.getResponseTimestamp() : h.getRequestTimestamp(),
                    Comparator.nullsFirst(Comparator.naturalOrder())))
                .ifPresent(last -> byNode.computeIfAbsent(last.getServerName(), k -> new ArrayList<>()).add(t.getTransactionId()));
        }
        byNode.forEach((node, stalled) -> alerts.raise(RULE_KEY + ":" + node, AlertSeverity.HIGH, node, null,
            stalled.size() == 1 ? stalled.get(0) : null,
            "[Timed out] " + stalled.size() + " transaction(s) stalled after " + node,
            stalled.size() + " transaction(s) last seen on " + node + " had no final response code and no terminal hop "
                + timeoutMinutes + " minutes after their last log entry arrived, e.g. "
                + String.join(", ", stalled.subList(0, Math.min(10, stalled.size())))
                + ". Filter Transactions by status 'Timed out' to review them."));
    }
}
