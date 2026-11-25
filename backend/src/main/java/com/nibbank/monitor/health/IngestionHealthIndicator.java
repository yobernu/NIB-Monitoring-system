package com.nibbank.monitor.health;

import com.nibbank.monitor.service.ingestion.IngestionJobService;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/** {@code ingestion}: the upload spool is writable and the ingestion workers accept jobs. */
@Component("ingestion")
public class IngestionHealthIndicator implements HealthIndicator {

    private final IngestionJobService jobService;

    public IngestionHealthIndicator(IngestionJobService jobService) {
        this.jobService = jobService;
    }

    @Override
    public Health health() {
        IngestionJobService.HealthSnapshot s = jobService.healthSnapshot();
        Health.Builder builder = s.spoolWritable() && s.workerAvailable() ? Health.up() : Health.down();
        return builder
            .withDetail("spoolWritable", s.spoolWritable())
            .withDetail("workerAvailable", s.workerAvailable())
            .withDetail("queuedUploads", s.queuedUploads())
            .withDetail("runningJobs", s.runningJobs())
            .withDetail("retryingJobs", s.retrying())
            .withDetail("workers", s.workers())
            .withDetail("busyWorkers", s.busyWorkers())
            .build();
    }
}
