package com.nibbank.monitor.config;

import com.nibbank.monitor.repository.SystemConfigRepository;
import com.nibbank.monitor.service.EncryptionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

/**
 * NFR-1.1: the SMTP password is kept AES-256-GCM encrypted in {@code system_configs}. {@code NIB_SMTP_PASSWORD} is
 * needed only once (DataInitializer encrypts it on start-up, also to rotate it); afterwards it can be removed
 * from the environment file and the mail sender authenticates with the decrypted stored value.
 */
@Component
public class SmtpCredentialInitializer {

    static final String CONFIG_KEY = "SMTP_PASSWORD";
    private static final Logger log = LoggerFactory.getLogger(SmtpCredentialInitializer.class);

    private final ObjectProvider<JavaMailSender> mailSender;
    private final SystemConfigRepository systemConfigRepository;
    private final EncryptionService encryptionService;

    public SmtpCredentialInitializer(ObjectProvider<JavaMailSender> mailSender,
                                     SystemConfigRepository systemConfigRepository,
                                     EncryptionService encryptionService) {
        this.mailSender = mailSender;
        this.systemConfigRepository = systemConfigRepository;
        this.encryptionService = encryptionService;
    }

    /** Runs after the start-up runners, i.e. after DataInitializer stored or rotated the encrypted value. */
    @EventListener(ApplicationReadyEvent.class)
    public void applyStoredPassword() {
        if (!(mailSender.getIfAvailable() instanceof JavaMailSenderImpl sender)) {
            return;
        }
        if (sender.getPassword() != null && !sender.getPassword().isBlank()) {
            return; // supplied by the environment for this start
        }
        systemConfigRepository.findByConfigKey(CONFIG_KEY).ifPresent(config -> {
            try {
                sender.setPassword(encryptionService.decrypt(config.getEncryptedValue()));
                log.info("SMTP authentication uses the encrypted password stored in system_configs");
            } catch (RuntimeException e) {
                log.error("The stored SMTP password cannot be decrypted with the current NIB_AES_MASTER_KEY; "
                    + "set NIB_SMTP_PASSWORD once to re-encrypt it. E-mail authentication will fail until then.");
            }
        });
    }
}
