package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.entity.TransactionHop;
import com.nibbank.monitor.entity.TransactionTrace;
import com.nibbank.monitor.repository.ServerNodeRepository;
import com.nibbank.monitor.repository.TransactionTraceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.nibbank.monitor.settings.SettingKeys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.IntSupplier;

/**
 * A transaction that stays IN_PROGRESS — no final code and no terminal hop — while nothing new has arrived for it
 * for the configured transaction time-out (by arrival time, so back-filled files get the same grace period)
 * becomes TIMED_OUT. The status is reversible: when more hops of the transaction arrive later, correlation re-evaluates it.
 * <p>
 * Only a transaction that stalled while <i>live</i> raises an alert (one de-duplicated HIGH alert per node where such
 * transactions were last seen). Live uses the same rule as log alerts ({@code IngestionChunkWriter#isLive}): its last
 * entry was no older than the configured live window plus the node's expected delivery interval when it
 * arrived; a window of 0 treats every transaction as live. Transactions from back-filled (historical) files are marked
 * TIMED_OUT for review without an alert — their file already raised one {@code BACKFILL} summary.
 */
@Service
public class TraceTimeoutService {

    private static final Logger log = LoggerFactory.getLogger(TraceTimeoutService.class);
    static final int BATCH = 1000;
    static final String RULE_KEY = "TIMEOUT";

    private final TransactionTraceRepository traces;
    private final ServerNodeRepository nodes;
    private final RuleAlertPublisher alerts;
    private final Clock clock;
    private final IntSupplier timeoutMinutes;
    private final IntSupplier liveWindowMinutes;
    private TransactionTemplate tx;

    @Autowired
    public TraceTimeoutService(TransactionTraceRepository traces, ServerNodeRepository nodes, RuleAlertPublisher alerts,
                               Clock clock, SettingsService settings) {
        this(traces, nodes, alerts, clock,
            () -> settings.integer(SettingKeys.TRANSACTION_TIMEOUT_MINUTES),
            () -> settings.integer(SettingKeys.ALERTS_LIVE_WINDOW_MINUTES));
    }

    /** Fixed thresholds (tests). */
    public TraceTimeoutService(TransactionTraceRepository traces, ServerNodeRepository nodes, RuleAlertPublisher alerts, Clock clock,
                               int timeoutMinutes, int liveWindowMinutes) {
        this(traces, nodes, alerts, clock, () -> timeoutMinutes, () -> liveWindowMinutes);
    }

    private TraceTimeoutService(TransactionTraceRepository traces, ServerNodeRepository nodes, RuleAlertPublisher alerts,
                                Clock clock, IntSupplier timeoutMinutes, IntSupplier liveWindowMinutes) {
        this.traces = traces;
        this.nodes = nodes;
        this.alerts = alerts;
        this.clock = clock;
        this.timeoutMinutes = timeoutMinutes;
        this.liveWindowMinutes = liveWindowMinutes;
    }

    private int liveWindowMinutes() {
        return Math.max(0, liveWindowMinutes.getAsInt());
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
        int timeout = timeoutMinutes.getAsInt();
        if (timeout <= 0) {
            return 0;
        }
        LocalDateTime cutoff = LocalDateTime.now(clock).minusMinutes(timeout);
        List<String> ids = traces.findTimeoutCandidates(cutoff, PageRequest.of(0, BATCH));
        if (ids.isEmpty()) {
            return 0;
        }
        String reason = "No final status received within " + timeout + " minutes.";
        int marked = traces.markTimedOut(ids, cutoff, reason);
        if (marked > 0) {
            raiseAlerts(ids, timeout);
        }
        return marked;
    }

    /** One de-duplicated alert per node where live timed-out transactions were last seen; back-filled ones are only counted. */
    private void raiseAlerts(List<String> ids, int timeout) {
        Map<String, Integer> intervals = liveWindowMinutes() == 0 ? Map.of() : expectedIntervals();
        Map<String, List<String>> byNode = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        int backfilled = 0;
        for (TransactionTrace t : traces.findAllWithHopsByTransactionIdIn(ids)) {
            if (!TraceStatusEvaluator.TIMED_OUT.equals(t.getStatus())) {
                continue;
            }
            Optional<TransactionHop> last = t.getHops().stream()
                .max(Comparator.comparing(TraceTimeoutService::lastSeen, Comparator.nullsFirst(Comparator.naturalOrder())));
            if (last.isEmpty()) {
                continue;
            }
            if (!stalledLive(t, last.get(), intervals)) {
                backfilled++;
                continue;
            }
            byNode.computeIfAbsent(last.get().getServerName(), k -> new ArrayList<>()).add(t.getTransactionId());
        }
        if (backfilled > 0) {
            log.info("{} back-filled transaction(s) marked TIMED_OUT without an alert (their last entry was older than the live window when it arrived)",
                backfilled);
        }
        byNode.forEach((node, stalled) -> alerts.raise(RULE_KEY + ":" + node, AlertSeverity.HIGH, node, null,
            stalled.size() == 1 ? stalled.get(0) : null,
            "[Timed out] " + stalled.size() + " transaction(s) stalled after " + node,
            stalled.size() + " transaction(s) last seen on " + node + " had no final response code and no terminal hop "
                + timeout + " minutes after their last log entry arrived, e.g. "
                + String.join(", ", stalled.subList(0, Math.min(10, stalled.size())))
                + ". Filter Transactions by status 'Timed out' to review them."));
    }

    /**
     * Whether the transaction was live when it stalled: its last entry (log time) was no older than the live window plus
     * the node's expected delivery interval at the time it arrived. When either time is unknown it counts as live, so an
     * alert is never suppressed for lack of data.
     */
    boolean stalledLive(TransactionTrace trace, TransactionHop last, Map<String, Integer> intervals) {
        int window = liveWindowMinutes();
        if (window == 0) {
            return true;
        }
        LocalDateTime seen = lastSeen(last);
        LocalDateTime arrived = trace.getUpdatedAt() != null ? trace.getUpdatedAt() : trace.getCreatedAt();
        if (seen == null || arrived == null) {
            return true;
        }
        Integer interval = last.getServerName() == null ? null : intervals.get(last.getServerName().toLowerCase(Locale.ROOT));
        return !seen.isBefore(arrived.minusMinutes(window + (interval == null ? 0L : interval)));
    }

    private Map<String, Integer> expectedIntervals() {
        Map<String, Integer> byName = new HashMap<>();
        for (ServerNode n : nodes.findAll()) {
            if (n.getName() != null && n.getExpectedIntervalMinutes() != null) {
                byName.put(n.getName().toLowerCase(Locale.ROOT), n.getExpectedIntervalMinutes());
            }
        }
        return byName;
    }

    private static LocalDateTime lastSeen(TransactionHop h) {
        return h.getResponseTimestamp() != null ? h.getResponseTimestamp() : h.getRequestTimestamp();
    }
}
