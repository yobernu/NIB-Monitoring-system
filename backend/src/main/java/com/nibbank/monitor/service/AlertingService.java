package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.repository.AlertEventRepository;
import com.nibbank.monitor.settings.SettingKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class AlertingService {

    private static final Logger log = LoggerFactory.getLogger(AlertingService.class);

    private final AlertEventRepository alertEventRepository;
    private final Optional<JavaMailSender> mailSender;
    /** Sender, recipients and the on/off switch are read per dispatch (settings page, group "Alert e-mail"). */
    private final SettingsService settings;

    public AlertingService(AlertEventRepository alertEventRepository,
                           Optional<JavaMailSender> mailSender,
                           SettingsService settings) {
        this.alertEventRepository = alertEventRepository;
        this.mailSender = mailSender;
        this.settings = settings;
    }

    public Page<AlertEvent> getPagedAlerts(AlertSeverity severity, Boolean acknowledged, String search, Pageable pageable) {
        Specification<AlertEvent> spec = Specification.where(null);

        if (severity != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("severity"), severity));
        }

        if (acknowledged != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("acknowledged"), acknowledged));
        }

        if (search != null && !search.isBlank()) {
            // Escaped: a % or _ an operator types is part of the text they are looking for, not a wildcard
            String pattern = "%" + com.nibbank.monitor.persistence.LogSearch.escapeLike(
                search.trim().toLowerCase(java.util.Locale.ROOT)) + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("title")), pattern, '\\'),
                cb.like(cb.lower(root.get("description")), pattern, '\\'),
                cb.like(cb.lower(root.get("serverName")), pattern, '\\'),
                cb.like(cb.lower(root.get("serviceName")), pattern, '\\')
            ));
        }

        return alertEventRepository.findAll(spec, pageable);
    }

    public long getUnacknowledgedCount() {
        return alertEventRepository.countByAcknowledgedFalse();
    }

    public List<AlertEvent> getAllAlerts() {
        return alertEventRepository.findAll();
    }

    public List<AlertEvent> getUnacknowledgedAlerts() {
        return alertEventRepository.findByAcknowledgedFalseOrderByCreatedAtDesc();
    }

    @Transactional
    public AlertEvent acknowledgeAlert(Long alertId, String username) {
        AlertEvent alert = alertEventRepository.findById(alertId)
            .orElseThrow(() -> com.nibbank.monitor.exception.ApiException.notFound("Alert not found"));

        alert.setAcknowledged(true);
        alert.setAcknowledgedBy(username != null ? username : "OPERATOR");
        alert.setAcknowledgedAt(LocalDateTime.now());
        return alertEventRepository.save(alert);
    }

    /** Outcome of an e-mail dispatch attempt; never reports success that did not happen. */
    public record DispatchResult(boolean dispatched, String message) {
    }

    public boolean isEmailEnabled() {
        return settings.flag(SettingKeys.ALERT_EMAIL_ENABLED) && mailSender.isPresent();
    }

    /**
     * Sends the alert to the operations mailbox as an HTML + plain-text e-mail.
     * All dynamic values are HTML-escaped and PII-masked; the subject is stripped of control characters
     * (header injection). When e-mail is disabled nothing is marked as sent.
     */
    @Transactional
    public DispatchResult dispatchEmailNotification(Long alertId) {
        AlertEvent alert = alertEventRepository.findById(alertId)
            .orElseThrow(() -> com.nibbank.monitor.exception.ApiException.notFound("Alert not found"));

        if (!isEmailEnabled()) {
            log.info("E-mail dispatch requested for alert {} but e-mail notifications are disabled", alertId);
            return new DispatchResult(false, "Email notifications are disabled on this deployment");
        }

        String fromEmail = settings.text(SettingKeys.ALERT_EMAIL_FROM);
        String toEmail = settings.text(SettingKeys.ALERT_EMAIL_TO);
        try {
            jakarta.mail.internet.MimeMessage message = mailSender.get().createMimeMessage();
            org.springframework.mail.javamail.MimeMessageHelper helper =
                new org.springframework.mail.javamail.MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(fromEmail);
            helper.setTo(toEmail.split(","));
            helper.setSubject(subjectFor(alert));
            helper.setText(plainBody(alert), htmlBody(alert));
            mailSender.get().send(message);

            alert.setEmailDispatched(true);
            alert.setDispatchError(null);
            alertEventRepository.save(alert);
            log.info("Alert {} e-mailed to {}", alertId, toEmail);
            return new DispatchResult(true, "Alert e-mailed to " + toEmail);
        } catch (Exception e) {
            log.error("Failed to e-mail alert {} to {}: {}", alertId, toEmail, e.getClass().getSimpleName());
            alert.setEmailDispatched(false);
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            alert.setDispatchError(reason.length() > 250 ? reason.substring(0, 250) : reason);
            alertEventRepository.save(alert);
            return new DispatchResult(false, "Email could not be delivered. The failure has been recorded on the alert.");
        }
    }

    static String subjectFor(AlertEvent alert) {
        String raw = "[NIB NOC " + alert.getSeverity() + "] " + com.nibbank.monitor.util.PiiMasker.maskText(alert.getTitle());
        String clean = raw.replaceAll("[\\r\\n\\t\\u0000-\\u001F\\u007F]", " ");
        return clean.length() > 200 ? clean.substring(0, 200) : clean;
    }

    private static String value(Object v) {
        return v == null ? "-" : com.nibbank.monitor.util.PiiMasker.maskText(String.valueOf(v));
    }

    static String plainBody(AlertEvent a) {
        return "Severity: " + a.getSeverity()
            + "\nServer: " + value(a.getServerName())
            + "\nService: " + value(a.getServiceName())
            + "\nTransaction ID: " + value(a.getTransactionId())
            + "\nRaised at: " + value(a.getCreatedAt())
            + "\n\nDetails:\n" + value(a.getDescription())
            + "\n\n-- NiB Monitor (customer data masked). Do not reply to this message.";
    }

    static String htmlBody(AlertEvent a) {
        java.util.function.Function<Object, String> esc = v -> org.springframework.web.util.HtmlUtils.htmlEscape(value(v));
        String row = "<tr><td style=\"padding:4px 12px 4px 0;color:#6B6560\">%s</td><td style=\"padding:4px 0;color:#1C1917\">%s</td></tr>";
        return "<div style=\"font-family:Segoe UI,Arial,sans-serif;font-size:14px;color:#1C1917\">"
            + "<div style=\"border-left:4px solid #6B3410;padding:8px 12px;background:#FAF4EE\">"
            + "<strong>" + esc.apply(a.getTitle()) + "</strong></div>"
            + "<table style=\"margin-top:12px;border-collapse:collapse\">"
            + String.format(row, "Severity", esc.apply(a.getSeverity()))
            + String.format(row, "Server", esc.apply(a.getServerName()))
            + String.format(row, "Service", esc.apply(a.getServiceName()))
            + String.format(row, "Transaction ID", esc.apply(a.getTransactionId()))
            + String.format(row, "Raised at", esc.apply(a.getCreatedAt()))
            + "</table>"
            + "<p style=\"white-space:pre-wrap;margin-top:12px\">" + esc.apply(a.getDescription()) + "</p>"
            + "<p style=\"color:#6B6560;font-size:12px\">NiB Monitor &middot; customer data masked &middot; do not reply</p>"
            + "</div>";
    }
}
