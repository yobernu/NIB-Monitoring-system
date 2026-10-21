package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.entity.AlertSeverity;
import com.nibbank.monitor.repository.AlertEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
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

    @Value("${nib.alerts.email.enabled:false}")
    private boolean emailEnabled;

    @Value("${nib.alerts.email.from:alerts@nibbank.et}")
    private String fromEmail;

    @Value("${nib.alerts.email.to:operations@nibbank.et}")
    private String toEmail;

    public AlertingService(AlertEventRepository alertEventRepository,
                           Optional<JavaMailSender> mailSender) {
        this.alertEventRepository = alertEventRepository;
        this.mailSender = mailSender;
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
            String pattern = "%" + search.trim().toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("title")), pattern),
                cb.like(cb.lower(root.get("description")), pattern),
                cb.like(cb.lower(root.get("serverName")), pattern),
                cb.like(cb.lower(root.get("serviceName")), pattern)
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
            .orElseThrow(() -> new IllegalArgumentException("Alert not found: " + alertId));

        alert.setAcknowledged(true);
        alert.setAcknowledgedBy(username != null ? username : "OPERATOR");
        alert.setAcknowledgedAt(LocalDateTime.now());
        return alertEventRepository.save(alert);
    }

    @Transactional
    public boolean dispatchEmailNotification(Long alertId) {
        AlertEvent alert = alertEventRepository.findById(alertId)
            .orElseThrow(() -> new IllegalArgumentException("Alert not found: " + alertId));

        if (!emailEnabled || mailSender.isEmpty()) {
            log.info("[MOCK EMAIL GATEWAY] Critical Incident dispatched to {} | Subject: {} | Body: {}",
                toEmail, alert.getTitle(), alert.getDescription());
            alert.setEmailDispatched(true);
            alertEventRepository.save(alert);
            return true;
        }

        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(toEmail);
            message.setSubject("[NIB BANK NOC ALERT - " + alert.getSeverity() + "] " + alert.getTitle());
            message.setText("Server: " + alert.getServerName() +
                            "\nService: " + alert.getServiceName() +
                            "\nTransaction ID: " + alert.getTransactionId() +
                            "\nTimestamp: " + alert.getCreatedAt() +
                            "\n\nDetails:\n" + alert.getDescription());

            mailSender.get().send(message);
            alert.setEmailDispatched(true);
            alert.setDispatchError(null);
            alertEventRepository.save(alert);
            log.info("Email alert successfully dispatched to {}", toEmail);
            return true;
        } catch (Exception e) {
            log.error("Failed to dispatch email alert to {}", toEmail, e);
            alert.setEmailDispatched(false);
            alert.setDispatchError(e.getMessage());
            alertEventRepository.save(alert);
            return false;
        }
    }
}
