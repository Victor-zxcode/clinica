package com.microclinicplus.api.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

class MedicalDataCipherTest {

    private final MedicalDataCipher cipher =
            new MedicalDataCipher(Base64.getEncoder().encodeToString(new byte[32]));

    @Test
    void encryptsAndDecryptsClinicalTextWithDifferentNonces() {
        String clinicalText = "Informação clínica protegida";

        String first = cipher.encrypt(clinicalText);
        String second = cipher.encrypt(clinicalText);

        assertThat(first).startsWith("v1:").isNotEqualTo(second);
        assertThat(first).doesNotContain(clinicalText);
        assertThat(cipher.decrypt(first)).isEqualTo(clinicalText);
    }

    @Test
    void rejectsCiphertextThatWasChanged() {
        String encrypted = cipher.encrypt("anamnese");
        char replacement = encrypted.charAt(encrypted.length() - 1) == 'A' ? 'B' : 'A';
        String tampered = encrypted.substring(0, encrypted.length() - 1) + replacement;

        assertThatThrownBy(() -> cipher.decrypt(tampered))
                .isInstanceOf(IllegalStateException.class);
    }
}
