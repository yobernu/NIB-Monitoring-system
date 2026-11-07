package com.nibbank.monitor.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-GCM authenticated encryption for secrets at rest (NFR-1.1).
 * Ciphertext layout: Base64( 12-byte random IV || ciphertext || 16-byte tag ).
 * The master key must be exactly 256 bits, supplied as 64 hex characters (NIB_AES_MASTER_KEY);
 * anything else aborts startup rather than silently weakening the key.
 */
@Service
public class EncryptionService {

    private static final Logger log = LoggerFactory.getLogger(EncryptionService.class);

    private static final String ALGORITHM = "AES";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_LENGTH = 128; // bits
    private static final int IV_LENGTH = 12; // 96 bits recommended for GCM
    private static final int KEY_HEX_LENGTH = 64; // 32 bytes

    private final SecretKey secretKey;
    private final SecureRandom secureRandom;

    public EncryptionService(@Value("${nib.security.aes.master-key}") String hexKey) {
        this.secretKey = new SecretKeySpec(parseKey(hexKey), ALGORITHM);
        this.secureRandom = new SecureRandom();
    }

    private static byte[] parseKey(String hexKey) {
        String key = hexKey == null ? "" : hexKey.trim();
        if (key.length() != KEY_HEX_LENGTH || !key.matches("[0-9a-fA-F]+")) {
            throw new IllegalStateException(
                "nib.security.aes.master-key (NIB_AES_MASTER_KEY) must be exactly 64 hexadecimal characters (256-bit key)");
        }
        byte[] data = new byte[KEY_HEX_LENGTH / 2];
        for (int i = 0; i < KEY_HEX_LENGTH; i += 2) {
            data[i / 2] = (byte) ((Character.digit(key.charAt(i), 16) << 4) + Character.digit(key.charAt(i + 1), 16));
        }
        return data;
    }

    public String encrypt(String plaintext) {
        if (plaintext == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
            byte[] cipherText = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            ByteBuffer byteBuffer = ByteBuffer.allocate(iv.length + cipherText.length);
            byteBuffer.put(iv);
            byteBuffer.put(cipherText);
            return Base64.getEncoder().encodeToString(byteBuffer.array());
        } catch (Exception e) {
            log.error("AES-256-GCM encryption failure: {}", e.getClass().getSimpleName());
            throw new IllegalStateException("Encryption error occurred", e);
        }
    }

    public String decrypt(String base64CipherText) {
        if (base64CipherText == null || base64CipherText.isBlank()) {
            return null;
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(base64CipherText);
            if (decoded.length < IV_LENGTH + GCM_TAG_LENGTH / 8) {
                throw new IllegalArgumentException("Invalid encrypted payload length");
            }
            ByteBuffer byteBuffer = ByteBuffer.wrap(decoded);
            byte[] iv = new byte[IV_LENGTH];
            byteBuffer.get(iv);
            byte[] cipherText = new byte[byteBuffer.remaining()];
            byteBuffer.get(cipherText);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
            return new String(cipher.doFinal(cipherText), StandardCharsets.UTF_8);
        } catch (Exception e) {
            // Never log ciphertext or key material
            log.warn("AES-256-GCM decryption failure: {}", e.getClass().getSimpleName());
            throw new IllegalStateException("Decryption error occurred", e);
        }
    }
}
