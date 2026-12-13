package com.clinica.rag;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.logging.Level;
import java.util.logging.LogRecord;

import org.junit.jupiter.api.Test;

class PhiMaskingLoggingFilterTest {

    @Test
    void sanitizesLogMessageAndThrowableBeforeConsoleFormatting() {
        LogRecord record = new LogRecord(Level.WARNING,
                "question=Paciente tem histórico de diabetes; CPF 123.456.789-10");
        record.setThrown(new IllegalStateException("Alergia a amoxicilina; Bearer private-token paciente@example.com"));

        assertTrue(new PhiMaskingLoggingFilter().isLoggable(record));

        assertFalse(record.getMessage().contains("Paciente tem histórico de diabetes"));
        assertFalse(record.getMessage().contains("123.456.789-10"));
        assertFalse(record.getThrown().toString().contains("private-token"));
        assertFalse(record.getThrown().toString().contains("paciente@example.com"));
        assertFalse(record.getThrown().toString().contains("Alergia a amoxicilina"));
        assertTrue(record.getThrown().toString().contains("[REDACTED]"));
    }
}