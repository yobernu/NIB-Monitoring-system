package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.repository.AlertEventRepository;
import com.nibbank.monitor.settings.SettingKeys;
import com.nibbank.monitor.util.PiiMasker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.function.IntSupplier;

/**
 * Raises rule-based alerts with de-duplication: a new alert for a rule key is created only when no unacknowledged
 * alert with that key exists and none was raised within the configured alert cooldown, so an ongoing
 * problem produces one alert, not a flood. Descriptions are PII-masked (alerts are e-mailed and shown to everyone
 * on the alerts page).
 */
@Component
public class RuleAlertPublisher {

    public static final String RULES_SERVICE = "AlertRules";

    private final AlertEventRepository alertRepository;
    private final Clock clock;
    /** Read per alert, so a change on the settings page applies to the next one raised. */
    private final IntSupplier cooldownMinutes;

    @Autowired
    public RuleAlertPublisher(AlertEventRepository alertRepository, Clock clock, SettingsService settings) {
        this(alertRepository, clock, () -> settings.integer(SettingKeys.ALERT_RULES_COOLDOWN_MINUTES));
    }

    /** Fixed cooldown (tests). */
    public RuleAlertPublisher(AlertEventRepository alertRepository, Clock clock, int cooldownMinutes) {
        this(alertRepository, clock, () -> cooldownMinutes);
    }

    public RuleAlertPublisher(AlertEventRepository alertRepository, Clock clock, IntSupplier cooldownMinutes) {
        this.alertRepository = alertRepository;
        this.clock = clock;
        this.cooldownMinutes = cooldownMinutes;
    }

    private int cooldownMinutes() {
        return Math.max(0, cooldownMinutes.getAsInt());
    }

    /** @return the new alert, or empty when an open or recent alert with the same key exists */
    public Optional<AlertEvent> raise(String ruleKey, AlertSeverity severity, String serverName, String serviceName,
                                      String transactionId, String title, String description) {
        return raise(ruleKey, severity, serverName, serviceName, transactionId, null, title, description);
    }

    /** As {@link #raise(String, AlertSeverity, String, String, String, String, String)}, linked to a log entry. */
    public Optional<AlertEvent> raise(String ruleKey, AlertSeverity severity, String serverName, String serviceName,
                                      String transactionId, Long logEntryId, String title, String description) {
        String key = ruleKey.length() > 150 ? ruleKey.substring(0, 150) : ruleKey;
        LocalDateTime now = LocalDateTime.now(clock);
        if (alertRepository.existsByRuleKeyAndAcknowledgedFalse(key)
            || alertRepository.existsByRuleKeyAndCreatedAtAfter(key, now.minusMinutes(cooldownMinutes()))) {
            return Optional.empty();
        }
        AlertEvent alert = new AlertEvent(title.length() > 150 ? title.substring(0, 147) + "..." : title,
            PiiMasker.maskText(description), severity, serverName, serviceName == null ? RULES_SERVICE : serviceName,
            transactionId, logEntryId);
        alert.setId(null);
        alert.setRuleKey(key);
        return Optional.of(alertRepository.saveAndFlush(alert));
    }
}
