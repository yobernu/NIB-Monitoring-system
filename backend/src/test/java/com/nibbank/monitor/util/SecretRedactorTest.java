package com.nibbank.monitor.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SecretRedactorTest {

    @Test
    void redactsKeyValueJsonXmlAndAuthorizationForms() {
        assertRedacted("login ok password = Sup3r$ecret for user", "Sup3r$ecret", 1);
        assertRedacted("connect pwd=abc123;timeout=5", "abc123", 1);
        assertRedacted("{\"username\":\"svc\",\"password\":\"p@ss word\",\"pin\":\"4321\"}", "p@ss word", 2);
        assertRedacted("<Request><Pin>4321</Pin><ns:Otp>998877</ns:Otp></Request>", "998877", 2);
        assertRedacted("Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.e30.sig", "eyJhbGciOiJIUzI1NiJ9", 1);
        assertRedacted("api_key: k-123 client-secret=\"s3\"", "k-123", 2);
    }

    @Test
    void leavesProseAndNonSecretsAlone() {
        for (String text : new String[] {"password reset requested by customer", "PIN verification failed",
                "tokenized card ending 4421", "OTP sent to the customer", "transaction FT26208HRF1H settled"}) {
            SecretRedactor.Result r = SecretRedactor.redact(text);
            assertEquals(text, r.text());
            assertEquals(0, r.redactions(), text);
        }
        assertEquals(0, SecretRedactor.redact(null).redactions());
    }

    @Test
    void alreadyRedactedValuesAreNotCountedTwice() {
        SecretRedactor.Result once = SecretRedactor.redact("password=abc");
        SecretRedactor.Result twice = SecretRedactor.redact(once.text());
        assertEquals(once.text(), twice.text());
        assertEquals(0, twice.redactions());
    }

    private static void assertRedacted(String input, String secret, int expected) {
        SecretRedactor.Result r = SecretRedactor.redact(input);
        assertFalse(r.text().contains(secret), r.text());
        assertTrue(r.text().contains(SecretRedactor.MASK), r.text());
        assertEquals(expected, r.redactions(), r.text());
    }
}
