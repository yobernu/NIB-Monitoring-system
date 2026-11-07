package com.nibbank.monitor.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

/** NFR-1.1 — AES-256-GCM authenticated encryption at rest. */
class EncryptionServiceTest {

    private static final String KEY_A = "6e69622d62616e6b2d7365637572652d6b65792d323032362d61657332353621";
    private static final String KEY_B = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff";

    private final EncryptionService service = new EncryptionService(KEY_A);

    @ParameterizedTest
    @ValueSource(strings = {"Confidential-Nib-Key-999!", "", " ", "ሰላም ኒብ ባንክ — unicode ✓", "line1\nline2\ttab"})
    void roundTrip(String plaintext) {
        String cipher = service.encrypt(plaintext);
        assertNotEquals(plaintext, cipher);
        assertEquals(plaintext, service.decrypt(cipher));
    }

    @Test
    void roundTripLargePayload() {
        String big = "A".repeat(1_000_000);
        assertEquals(big, service.decrypt(service.encrypt(big)));
    }

    @Test
    void nullHandling() {
        assertNull(service.encrypt(null));
        assertNull(service.decrypt(null));
        assertNull(service.decrypt("  "));
    }

    @Test
    @DisplayName("Random 96-bit IV: same plaintext encrypts to different ciphertexts")
    void ivIsRandomPerEncryption() {
        String a = service.encrypt("same");
        String b = service.encrypt("same");
        assertNotEquals(a, b);
        byte[] ivA = java.util.Arrays.copyOf(Base64.getDecoder().decode(a), 12);
        byte[] ivB = java.util.Arrays.copyOf(Base64.getDecoder().decode(b), 12);
        assertFalse(java.util.Arrays.equals(ivA, ivB));
    }

    @Test
    @DisplayName("Ciphertext layout = 12-byte IV + plaintext + 16-byte GCM tag")
    void ciphertextLayout() {
        byte[] decoded = Base64.getDecoder().decode(service.encrypt("12345"));
        assertEquals(12 + 5 + 16, decoded.length);
    }

    @Test
    @DisplayName("Tampering with any byte is detected (GCM authentication)")
    void tamperingIsDetected() {
        byte[] decoded = Base64.getDecoder().decode(service.encrypt("SMTP-PASSWORD"));
        for (int i : new int[]{0, 11, 12, decoded.length - 1}) {
            byte[] copy = decoded.clone();
            copy[i] ^= 0x01;
            String tampered = Base64.getEncoder().encodeToString(copy);
            assertThrows(RuntimeException.class, () -> service.decrypt(tampered), "byte " + i + " tamper not detected");
        }
    }

    @Test
    void wrongKeyCannotDecrypt() {
        String cipher = service.encrypt("secret");
        EncryptionService other = new EncryptionService(KEY_B);
        assertThrows(RuntimeException.class, () -> other.decrypt(cipher));
    }

    @Test
    void malformedPayloadsAreRejected() {
        assertThrows(RuntimeException.class, () -> service.decrypt("not base64 !!!"));
        assertThrows(RuntimeException.class, () -> service.decrypt(Base64.getEncoder().encodeToString(new byte[5])));
        assertThrows(RuntimeException.class, () -> service.decrypt(Base64.getEncoder().encodeToString(new byte[20])));
    }

    /**
     * Security case: a short / malformed master key must be rejected at startup.
     * Today the service silently zero-pads it to 32 bytes, so a 16-byte (or empty) key
     * quietly produces weak "AES-256" encryption. Expected to FAIL until fixed.
     */
    @ParameterizedTest(name = "weak key rejected: ''{0}''")
    @ValueSource(strings = {"00112233445566778899aabbccddeeff", "", "abcd"})
    void weakOrShortMasterKeyIsRejected(String weakKey) {
        assertThrows(Exception.class, () -> new EncryptionService(weakKey),
            "A master key that is not exactly 256 bits must not be accepted");
    }
}
