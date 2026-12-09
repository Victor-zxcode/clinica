package com.microclinicplus.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

class TotpSecretCipherTest {

    private static final String KEY = encodeKey((byte) 0);
    private static final String MEDICAL_KEY = encodeKey((byte) 1);

    @Test
    void encryptsAndDecryptsSecretWithDifferentNonces() {
        TotpSecretCipher cipher = new TotpSecretCipher(KEY, MEDICAL_KEY);
        String secret = "JBSWY3DPEHPK3PXP";

        String first = cipher.encrypt(secret);
        String second = cipher.encrypt(secret);

        assertThat(first).startsWith("totp:v1:").isNotEqualTo(second).doesNotContain(secret);
        assertThat(cipher.decrypt(first)).isEqualTo(secret);
    }

    @Test
    void rejectsTamperedCiphertextAndIncompatibleKey() {
        TotpSecretCipher cipher = new TotpSecretCipher(KEY, MEDICAL_KEY);
        String encrypted = cipher.encrypt("JBSWY3DPEHPK3PXP");
        char replacement = encrypted.charAt("totp:v1:".length()) == 'A' ? 'B' : 'A';
        String tampered = encrypted.substring(0, "totp:v1:".length())
                + replacement
                + encrypted.substring("totp:v1:".length() + 1);

        assertThatThrownBy(() -> cipher.decrypt(tampered))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new TotpSecretCipher(MEDICAL_KEY, KEY).decrypt(encrypted))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsMalformedOrWrongLengthKeys() {
        assertThatThrownBy(() -> new TotpSecretCipher("not-base64!", MEDICAL_KEY))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new TotpSecretCipher(
                Base64.getEncoder().encodeToString(new byte[16]), MEDICAL_KEY))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new TotpSecretCipher(KEY, KEY))
                .isInstanceOf(IllegalStateException.class);
    }

    private static String encodeKey(byte value) {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, value);
        return Base64.getEncoder().encodeToString(key);
    }
}