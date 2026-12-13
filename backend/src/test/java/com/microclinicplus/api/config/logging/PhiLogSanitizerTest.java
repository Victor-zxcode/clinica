package com.microclinicplus.api.config.logging;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PhiLogSanitizerTest {

    @Test
    void masksClinicalFieldsPersonalIdentifiersAndCredentials() {
        String original = "request={\"texto\":\"Alergia a amoxicilina\","
                + "\"cpf\":\"123.456.789-10\",\"authorization\":\"Bearer secret-token\"}"
                + " documento 987.654.321-00 email=paciente@example.com";

        String sanitized = PhiLogSanitizer.sanitize(original);

        assertFalse(sanitized.contains("Alergia a amoxicilina"));
        assertFalse(sanitized.contains("123.456.789-10"));
        assertFalse(sanitized.contains("secret-token"));
        assertFalse(sanitized.contains("paciente@example.com"));
        assertTrue(sanitized.contains("[REDACTED]"));
        assertTrue(sanitized.contains("[CPF_REDACTED]"));
    }

    @Test
    void masksClinicalDataInsideFormattedExceptionOutput() {
        String exceptionOutput = "IllegalStateException: Alergia a amoxicilina; paciente 987.654.321-00\n"
                + " at com.example.Service.call(Service.java:42)";

        String maskedOutput = new ExposedLogMaskingConverter().mask(exceptionOutput);

        assertFalse(maskedOutput.contains("Paciente usa amoxicilina"));
        assertFalse(maskedOutput.contains("Alergia a amoxicilina"));
        assertFalse(maskedOutput.contains("987.654.321-00"));
        assertTrue(maskedOutput.contains("Service.java:42"));
    }

    private static final class ExposedLogMaskingConverter extends LogMaskingConverter {

        private String mask(String output) {
            return transform(null, output);
        }
    }
}