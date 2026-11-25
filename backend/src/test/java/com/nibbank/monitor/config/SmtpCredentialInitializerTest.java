package com.nibbank.monitor.config;

import com.nibbank.monitor.entity.SystemConfig;
import com.nibbank.monitor.repository.SystemConfigRepository;
import com.nibbank.monitor.service.EncryptionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** NFR-1.1: the mail sender authenticates with the AES-GCM encrypted password from system_configs. */
class SmtpCredentialInitializerTest {

    private final EncryptionService encryption = new EncryptionService("0f1e2d3c4b5a69788796a5b4c3d2e1f00f1e2d3c4b5a69788796a5b4c3d2e1f0");
    private final SystemConfigRepository configs = mock(SystemConfigRepository.class);

    @SuppressWarnings("unchecked")
    private SmtpCredentialInitializer initializer(JavaMailSender sender) {
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);
        return new SmtpCredentialInitializer(provider, configs, encryption);
    }

    @Test
    void storedEncryptedPasswordIsUsedWhenTheEnvironmentHasNone() {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        when(configs.findByConfigKey("SMTP_PASSWORD")).thenReturn(Optional.of(
            new SystemConfig("SMTP_PASSWORD", encryption.encrypt("relay-secret-2026"), "smtp", true)));
        initializer(sender).applyStoredPassword();
        assertEquals("relay-secret-2026", sender.getPassword());
    }

    @Test
    void environmentPasswordWins() {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setPassword("from-env");
        initializer(sender).applyStoredPassword();
        assertEquals("from-env", sender.getPassword());
        verifyNoInteractions(configs);
    }

    @Test
    void undecryptableValueLeavesThePasswordUnsetInsteadOfFailingStartup() {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        EncryptionService otherKey = new EncryptionService("a0b1c2d3e4f5061728394a5b6c7d8e9fa0b1c2d3e4f5061728394a5b6c7d8e9f");
        when(configs.findByConfigKey("SMTP_PASSWORD")).thenReturn(Optional.of(
            new SystemConfig("SMTP_PASSWORD", otherKey.encrypt("old"), "smtp", true)));
        assertDoesNotThrow(() -> initializer(sender).applyStoredPassword());
        assertNull(sender.getPassword());
    }

    @Test
    void noMailSenderNoWork() {
        assertDoesNotThrow(() -> initializer(null).applyStoredPassword());
        verifyNoInteractions(configs);
    }
}
