package com.microclinicplus.api.clinic;

import java.util.UUID;

public record RagOutboxEvent(
        UUID id,
        String aggregateType,
        String aggregateId,
        String payload,
        int attemptCount,
        int maxAttempts) {
}