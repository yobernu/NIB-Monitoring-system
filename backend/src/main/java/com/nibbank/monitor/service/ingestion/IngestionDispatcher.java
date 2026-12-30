package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.IngestionJob;
import com.nibbank.monitor.entity.IngestionJob.Status;
import com.nibbank.monitor.repository.IngestionJobRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingKeys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;

/**
 * Runs ingestion jobs. The database is the queue: every {@code nib.ingestion.dispatch-interval-ms} (and right after
 * a job is queued or finishes) QUEUED jobs, and RETRYING jobs whose back-off has elapsed, are handed to a pool of
 * {@code nib.ingestion.workers} threads — at most one running job per node, so a node's files are ingested in
 * order and one huge file cannot starve the other nodes.
 * <p>
 * A job that is RUNNING in the database but not on a worker of this instance is put back to QUEUED and resumes after
 * its last committed chunk: at start-up all of them (a crash or restart stopped them), later only those without
 * progress for {@code nib.ingestion.stale-running-minutes} (a lost status write). One instance per database (NFR-3.1).
 * The pool is separate from Spring's scheduler, so alert rules, time-outs and retention never wait for a 2 GB file.
 */
@Component
public class IngestionDispatcher {

    private static final Logger log = LoggerFactory.getLogger(IngestionDispatcher.class);

    private final IngestionJobRepository jobs;
    private final IngestionJobRunner runner;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final int workers;
    private final long intervalMs;
    /** Read per tick, so the crashed-job grace period can be changed on the settings page. */
    private final IntSupplier staleRunningMinutes;
    private volatile boolean recovered;
    private final ExecutorService pool;
    private final ScheduledExecutorService ticker;
    /** jobId → node of the jobs executing on this instance. */
    private final Map<Long, String> active = new ConcurrentHashMap<>();
    private volatile boolean started;

    public IngestionDispatcher(IngestionJobRepository jobs, IngestionJobRunner runner, TransactionTemplate tx, Clock clock,
                               @Value("${nib.ingestion.workers:3}") int workers,
                               @Value("${nib.ingestion.dispatch-interval-ms:2000}") long intervalMs,
                               SettingsService settings) {
        this.jobs = jobs;
        this.runner = runner;
        this.tx = tx;
        this.clock = clock;
        this.workers = Math.max(1, workers);
        this.intervalMs = Math.max(100, intervalMs);
        this.staleRunningMinutes = () -> Math.max(1, settings.integer(SettingKeys.INGESTION_STALE_RUNNING_MINUTES));
        AtomicInteger seq = new AtomicInteger();
        this.pool = Executors.newFixedThreadPool(this.workers, r -> daemon(r, "ingest-" + seq.incrementAndGet()));
        this.ticker = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "ingest-dispatch"));
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!started) {
            started = true;
            ticker.scheduleWithFixedDelay(this::tick, 0, intervalMs, TimeUnit.MILLISECONDS);
        }
    }

    /** Asks for a dispatch pass now (a job was queued or a worker became free). */
    public void wakeUp() {
        if (started && !ticker.isShutdown()) {
            try {
                ticker.execute(this::tick);
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                // shutting down
            }
        }
    }

    void tick() {
        try {
            requeueOrphans();
            dispatch();
        } catch (Exception e) {
            log.warn("Ingestion dispatch pass failed: {}", e.toString());
        }
    }

    private void requeueOrphans() {
        LocalDateTime now = LocalDateTime.now(clock);
        // First pass after start-up: nothing runs here yet, so every RUNNING job was stopped by the restart
        LocalDateTime staleBefore = recovered ? now.minusMinutes(staleRunningMinutes.getAsInt()) : now.plusSeconds(1);
        recovered = true;
        for (IngestionJob job : jobs.findByStatusOrderByIdAsc(Status.RUNNING)) {
            if (!active.containsKey(job.getId())) {
                Integer n = tx.execute(s -> jobs.requeueRunning(job.getId(), staleBefore, now));
                if (n != null && n > 0) {
                    log.info("Ingestion job {} ('{}') was not running on any worker; re-queued to resume after line {}",
                        job.getId(), job.getFileName(), job.getLinesRead());
                }
            }
        }
    }

    private void dispatch() {
        if (active.size() >= workers) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        Set<String> busy = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        busy.addAll(active.values());
        for (IngestionJob job : jobs.findDispatchable(now, PageRequest.of(0, 200))) {
            if (active.size() >= workers) {
                return;
            }
            String node = job.getServerName() == null ? "" : job.getServerName();
            if (busy.contains(node)) {
                continue;
            }
            Status from = job.getStatus();
            Integer won = tx.execute(s -> jobs.markRunning(job.getId(), from, now));
            if (won == null || won == 0) {
                continue;
            }
            busy.add(node);
            active.put(job.getId(), node);
            try {
                pool.execute(() -> work(job.getId()));
            } catch (java.util.concurrent.RejectedExecutionException e) {
                active.remove(job.getId()); // shutting down: re-queued on the next start
                return;
            }
        }
    }

    private void work(Long jobId) {
        try {
            runner.run(jobId);
        } finally {
            active.remove(jobId);
            wakeUp();
        }
    }

    /** Worker availability for health checks and the ingestion status view. */
    public record Snapshot(boolean available, int workers, int busy) {
    }

    public Snapshot snapshot() {
        return new Snapshot(started && !pool.isShutdown(), workers, active.size());
    }

    @PreDestroy
    public void shutdown() {
        ticker.shutdownNow();
        pool.shutdownNow(); // running jobs stop between chunks, stay RUNNING and resume after the restart
        try {
            pool.awaitTermination(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
