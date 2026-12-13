package com.clinica.rag;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PhiLogSanitizer {

    private static final Pattern SENSITIVE_FIELDS = Pattern.compile(
            "(?i)([\\\"']?(?:authorization|x-internal-token|access_token|refresh_token|api[_-]?key|"
                    + "password|secret|cpf|email|telefone|phone|nome|name|pergunta|question|prompt|"
                    + "resposta|response|contexto|context|texto|text|anamnese|queixa(?:Principal)?|"
                    + "diagnostico|diagnosis|condutaMedica|exameFisico|observacoes|clinicalData)"
                    + "[\\\"']?\\s*[:=]\\s*)(\\\"(?:\\\\.|[^\\\"\\\\])*\\\"|"
                    + "'(?:\\\\.|[^'\\\\])*'|[^,;\\r\\n}]+)");
    private static final Pattern CPF = Pattern.compile("(?<!\\d)\\d{3}[.\\s]?\\d{3}[.\\s]?\\d{3}[-\\s]?\\d{2}(?!\\d)");
    private static final Pattern BEARER = Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]+=*");
    private static final Pattern JWT = Pattern.compile(
            "(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}(?![A-Za-z0-9_-])");
    private static final Pattern EMAIL = Pattern.compile("(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b");

    private PhiLogSanitizer() {
    }

    static String sanitize(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        Matcher matcher = SENSITIVE_FIELDS.matcher(value);
        StringBuffer sanitized = new StringBuffer();
        while (matcher.find()) {
            matcher.appendReplacement(
                    sanitized, Matcher.quoteReplacement(matcher.group(1) + "\"[REDACTED]\""));
        }
        matcher.appendTail(sanitized);
        String result = CPF.matcher(sanitized.toString()).replaceAll("[CPF_REDACTED]");
        result = BEARER.matcher(result).replaceAll("Bearer [TOKEN_REDACTED]");
        result = JWT.matcher(result).replaceAll("[TOKEN_REDACTED]");
        return EMAIL.matcher(result).replaceAll("[EMAIL_REDACTED]");
    }
}