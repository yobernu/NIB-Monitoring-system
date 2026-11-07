package com.nibbank.monitor.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/** Free-text PII masking used for messages, raw lines, exception text, alerts and chatbot replies. */
class PiiMaskerTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "Transfer from +251911223344 failed",
        "SMS to 0911223344 queued",
        "<PhoneNumber>+251911223344</PhoneNumber>",
        "{\"phoneNumber\":\"251911223344\"}",
        "Account 700012345678 debited",
        "<SenderAccount>700012345678</SenderAccount>",
        "{\"accountNumber\":\"1000123456789\"}",
        "2026-10-01 | INFO | srv | Svc | TX-1 | +251911223344 | 700012345678 | 1.00 | msg"
    })
    void masksPhonesAndAccountsInText(String text) {
        String masked = PiiMasker.maskText(text);
        assertFalse(masked.matches(".*\\d{10,}.*"), "unmasked digits remain: " + masked);
        assertTrue(masked.contains("****"));
    }

    @Test
    void preservesNonPiiTokens() {
        String text = "2026-10-01 10:15:30.100 TX-NIB-10001 FT26209L6VB6 amount 2500.00 ETB ip 10.10.20.15 code 51 took 4500ms";
        assertEquals(text, PiiMasker.maskText(text));
    }

    @Test
    void doesNotTouchDecimalAmounts() {
        assertEquals("Amount 12345678901.50 posted", PiiMasker.maskText("Amount 12345678901.50 posted"));
        assertEquals("Debited account 7000****5678.", PiiMasker.maskText("Debited account 700012345678."));
    }

    @Test
    void masksMultipleOccurrencesAndKeepsLayout() {
        assertEquals("from 7000****5678 to 1000****6789 via +2519****3344",
            PiiMasker.maskText("from 700012345678 to 1000123456789 via +251911223344"));
    }

    @Test
    void nameMasking() {
        assertEquals("A**** K*****", PiiMasker.maskName("Abebe Kebede"));
        assertEquals("T*", PiiMasker.maskName("Ty"));
        assertNull(PiiMasker.maskName("  "));
    }

    @Test
    void nullAndEmptyAreSafe() {
        assertNull(PiiMasker.maskText(null));
        assertEquals("", PiiMasker.maskText(""));
    }
}
