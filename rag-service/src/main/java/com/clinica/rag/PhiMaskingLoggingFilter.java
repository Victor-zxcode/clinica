package com.clinica.rag;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.logging.Filter;
import java.util.logging.LogRecord;

import io.quarkus.logging.LoggingFilter;

@LoggingFilter(name = "phiMasking")
public final class PhiMaskingLoggingFilter implements Filter {

    @Override
    public boolean isLoggable(LogRecord record) {
        record.setMessage(PhiLogSanitizer.sanitize(record.getMessage()));
        Object[] parameters = record.getParameters();
        if (parameters != null) {
            Object[] sanitizedParameters = new Object[parameters.length];
            for (int index = 0; index < parameters.length; index++) {
                Object parameter = parameters[index];
                sanitizedParameters[index] = parameter == null
                        ? null
                        : PhiLogSanitizer.sanitize(String.valueOf(parameter));
            }
            record.setParameters(sanitizedParameters);
        }
        if (record.getThrown() != null) {
            record.setThrown(sanitizeThrowable(record.getThrown(), new IdentityHashMap<>()));
        }
        return true;
    }

    private Throwable sanitizeThrowable(Throwable source, Map<Throwable, Throwable> sanitized) {
        Throwable existing = sanitized.get(source);
        if (existing != null) {
            return existing;
        }
        SanitizedThrowable result = new SanitizedThrowable(
                source.getClass().getName(), source.getMessage() == null ? null : "[REDACTED]");
        sanitized.put(source, result);
        result.setStackTrace(source.getStackTrace());
        if (source.getCause() != null) {
            result.initCause(sanitizeThrowable(source.getCause(), sanitized));
        }
        for (Throwable suppressed : source.getSuppressed()) {
            result.addSuppressed(sanitizeThrowable(suppressed, sanitized));
        }
        return result;
    }

    private static final class SanitizedThrowable extends RuntimeException {

        private final String originalType;

        private SanitizedThrowable(String originalType, String message) {
            super(message);
            this.originalType = originalType;
        }

        @Override
        public String toString() {
            String message = getLocalizedMessage();
            return message == null ? originalType : originalType + ": " + message;
        }
    }
}