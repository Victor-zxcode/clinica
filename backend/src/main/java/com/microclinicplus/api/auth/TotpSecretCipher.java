package com.microclinicplus.api.auth;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class TotpSecretCipher {

    private static final String PREFIX = "totp:v1:";
    private static final String ENVELOPE_PREFIX = "totp:";
    private static final int NONCE_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public TotpSecretCipher(
            @Value("${app.totp.encryption-key}") String encodedKey,
            @Value("${app.medical-data.key}") String encodedMedicalKey) {
        byte[] keyBytes = decodeKey(encodedKey, "TOTP_ENCRYPTION_KEY");
        byte[] medicalKeyBytes = decodeKey(encodedMedicalKey, "MEDICAL_DATA_KEY");
        if (MessageDigest.isEqual(keyBytes, medicalKeyBytes)) {
            throw new IllegalStateException("TOTP_ENCRYPTION_KEY must be different from MEDICAL_DATA_KEY.");
        }
        this.key = new SecretKeySpec(keyBytes, "AES");
    }

    public String encrypt(String value) {
        if (value == null) {
            return null;
        }
        byte[] nonce = new byte[NONCE_LENGTH];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, nonce));
            byte[] encrypted = cipher.doFinal(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(
                    ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted).array());
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not encrypt TOTP secret.", exception);
        }
    }

    public String decrypt(String value) {
        if (value == null) {
            return null;
        }
        if (!value.startsWith(PREFIX)) {
            throw new IllegalStateException("Stored TOTP secret has an unsupported encryption format.");
        }
        byte[] payload;
        try {
            payload = Base64.getDecoder().decode(value.substring(PREFIX.length()));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Stored TOTP secret is corrupted.", exception);
        }
        if (payload.length <= NONCE_LENGTH + TAG_LENGTH_BITS / 8) {
            throw new IllegalStateException("Stored TOTP secret is corrupted.");
        }

        byte[] nonce = java.util.Arrays.copyOfRange(payload, 0, NONCE_LENGTH);
        byte[] encrypted = java.util.Arrays.copyOfRange(payload, NONCE_LENGTH, payload.length);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, nonce));
            return new String(cipher.doFinal(encrypted), java.nio.charset.StandardCharsets.UTF_8);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not decrypt TOTP secret with the configured key.", exception);
        }
    }

    public boolean hasEncryptionPrefix(String value) {
        return value != null && value.startsWith(ENVELOPE_PREFIX);
    }

    private static byte[] decodeKey(String encodedKey, String name) {
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(encodedKey);
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new IllegalStateException(name + " must be a Base64-encoded 32-byte key.", exception);
        }
        if (keyBytes.length != 32) {
            throw new IllegalStateException(name + " must be a Base64-encoded 32-byte key.");
        }
        return keyBytes;
    }
}