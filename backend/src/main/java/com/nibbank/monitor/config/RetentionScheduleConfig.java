package com.nibbank.monitor.config;

import com.nibbank.monitor.service.RetentionService;
import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.CronExpression;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Runs the retention purge on the schedule an administrator set (setting {@code retention.cron}).
 * <p>
 * A {@code @Scheduled(cron = …)} annotation is fixed when the application starts, so the trigger is registered
 * by hand instead: the cron expression is read again after every run, and a change on the settings page moves
 * the next run without a restart.
 */
@Configuration
public class RetentionScheduleConfig implements SchedulingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(RetentionScheduleConfig.class);

    private final RetentionService retention;
    private final SettingsService settings;
    private final Clock clock;

    public RetentionScheduleConfig(RetentionService retention, SettingsService settings, Clock clock) {
        this.retention = retention;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addTriggerTask(retention::scheduledPurge, context -> {
            Instant last = context.lastCompletion() != null ? context.lastCompletion() : clock.instant();
            ZoneId zone = clock.getZone();
            LocalDateTime next = cron().next(LocalDateTime.ofInstant(last, zone));
            return next == null ? null : next.atZone(zone).toInstant();
        });
    }

    private CronExpression cron() {
        String expression = settings.text(SettingKeys.RETENTION_CRON);
        try {
            return CronExpression.parse(expression);
        } catch (IllegalArgumentException e) {
            log.error("The retention schedule \"{}\" is not a valid cron expression; the default is used until it is corrected",
                expression);
            return CronExpression.parse("0 30 2 * * *");
        }
    }
}
