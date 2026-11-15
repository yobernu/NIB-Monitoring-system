package com.nibbank.monitor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.nibbank.monitor.entity.AlertEvent;
import com.nibbank.monitor.support.AbstractIntegrationTest;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.TestPropertySource;

import java.io.ByteArrayOutputStream;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** FR-6.4 e-mail dispatch through Spring Mail (SMTP mocked at the JavaMailSender boundary). */
@TestPropertySource(properties = {
    "nib.alerts.email.enabled=true",
    "nib.alerts.email.to=noc@nibbank.et",
    "spring.datasource.url=jdbc:h2:mem:mailtest;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;IGNORECASE=TRUE;NON_KEYWORDS=TIMESTAMP,USER,VALUE"
})
class EmailDispatchTest extends AbstractIntegrationTest {

    @MockBean JavaMailSender mailSender;

    private Long alertId;

    @BeforeEach
    void seed() {
        reset(mailSender);
        when(mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        ingestPipe("2026-10-01 10:00:00 | CRITICAL | nib-superapp-srv01 | <script>alert(1)</script> | TX-MAIL-1 | +251911223344 | 700012345678 | 1.00 | Ledger down for 700012345678", true);
        alertId = alertRepo.findAll().get(0).getId();
    }

    private JsonNode dispatch() throws Exception {
        return body(mvc.perform(post("/api/alerts/" + alertId + "/dispatch-email").with(as("emeliya"))).andReturn());
    }

    @Test
    @DisplayName("Sends an HTML + text e-mail with escaped, masked content and marks the alert")
    void sendsEscapedMaskedEmail() throws Exception {
        JsonNode res = dispatch();
        assertTrue(res.get("dispatched").asBoolean());
        assertTrue(res.get("message").asText().contains("noc@nibbank.et"));

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        MimeMessage msg = captor.getValue();
        assertEquals("noc@nibbank.et", msg.getRecipients(Message.RecipientType.TO)[0].toString());
        assertTrue(msg.getSubject().startsWith("[NIB NOC CRITICAL]"));
        assertFalse(msg.getSubject().contains("\n") || msg.getSubject().contains("\r"));

        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        msg.writeTo(raw);
        String content = raw.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertFalse(content.contains("700012345678"), "PII in e-mail (any part)");
        assertTrue(msg.getContent() instanceof MimeMultipart);

        String html = partContent(msg, "text/html");
        String text = partContent(msg, "text/plain");
        assertNotNull(html, "HTML part missing");
        assertNotNull(text, "plain-text part missing");
        assertFalse(html.contains("<script>"), "HTML injection in the HTML part");
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertTrue(text.contains("TX-MAIL-1"));

        AlertEvent alert = alertRepo.findById(alertId).orElseThrow();
        assertTrue(alert.getEmailDispatched());
        assertNull(alert.getDispatchError());
    }

    /** Depth-first search for the first body part of the given MIME type. */
    private static String partContent(jakarta.mail.Part part, String mimeType) throws Exception {
        if (part.isMimeType(mimeType)) {
            return String.valueOf(part.getContent());
        }
        if (part.getContent() instanceof jakarta.mail.Multipart mp) {
            for (int i = 0; i < mp.getCount(); i++) {
                String found = partContent(mp.getBodyPart(i), mimeType);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @Test
    @DisplayName("SMTP failure is reported honestly and recorded on the alert")
    void failureIsReported() throws Exception {
        doThrow(new MailSendException("Connection refused: smtp.nibbank.et:587")).when(mailSender).send(any(MimeMessage.class));
        JsonNode res = dispatch();
        assertFalse(res.get("dispatched").asBoolean());
        assertTrue(res.get("message").asText().contains("could not be delivered"));
        AlertEvent alert = alertRepo.findById(alertId).orElseThrow();
        assertFalse(alert.getEmailDispatched());
        assertTrue(alert.getDispatchError().contains("Connection refused"));
    }

    @Test
    void unknownAlertIs404AndRbacApplies() throws Exception {
        assertEquals(404, statusOf(post("/api/alerts/999999/dispatch-email").with(as("emeliya"))));
        assertEquals(403, statusOf(post("/api/alerts/" + alertId + "/dispatch-email").with(as("taye"))));
        verify(mailSender, never()).send(any(MimeMessage.class));
    }
}
