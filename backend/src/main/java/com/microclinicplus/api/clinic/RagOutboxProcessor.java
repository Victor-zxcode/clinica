package com.microclinicplus.api.clinic;

import java.time.Instant;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.rag.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class RagOutboxProcessor {

    private static final Logger logger = LoggerFactory.getLogger(RagOutboxProcessor.class);
    private static final int MAX_EVENTS_PER_POLL = 50;
    private static final long BASE_RETRY_SECONDS = 10;
    private static final long MAX_BACKOFF_SECONDS = 3600;

    private final RagOutboxRepository repository;
    private final RagServiceClient ragServiceClient;
    private final ObjectMapper objectMapper;
    private final MedicalDataCipher cipher;
    private final ClinicService clinicService;

    public RagOutboxProcessor(
            RagOutboxRepository repository,
            RagServiceClient ragServiceClient,
            ObjectMapper objectMapper,
            MedicalDataCipher cipher,
            ClinicService clinicService) {
        this.repository = repository;
        this.ragServiceClient = ragServiceClient;
        this.objectMapper = objectMapper;
        this.cipher = cipher;
        this.clinicService = clinicService;
    }

    @Scheduled(fixedDelayString = "${app.rag.outbox.poll-interval:5000}")
    public void processPendingEvents() {
        for (int processed = 0; processed < MAX_EVENTS_PER_POLL; processed++) {
            Optional<RagOutboxEvent> event = repository.claimNextEvent();
            if (event.isEmpty()) {
                return;
            }
            process(event.get());
        }
    }

    private void process(RagOutboxEvent event) {
        try {
            long recordId = Long.parseLong(event.aggregateId());
            RagIndexRequest request;
            if ("BACKFILL".equals(event.payload())) {
                request = clinicService.ragIndexRequestForBackfill(recordId);
            } else {
                String payload = cipher.decrypt(event.payload());
                request = objectMapper.readValue(payload, RagIndexRequest.class);
                if (request.prontuarioId() <= 0) {
                    request = request.withProntuarioId(recordId);
                }
            }
            ragServiceClient.index(request);
            repository.markCompleted(event.id());
        } catch (Exception exception) {
            int attemptCount = event.attemptCount() + 1;
            boolean deadLetter = attemptCount >= event.maxAttempts();
            Instant nextRetryAt = deadLetter ? null : Instant.now().plusSeconds(backoffSeconds(attemptCount));
            String error = exception.getClass().getSimpleName();
            repository.recordFailure(event.id(), attemptCount, error, nextRetryAt, deadLetter);
            if (deadLetter) {
                logger.error("Indexação RAG encaminhada para DLQ após {} tentativas (evento {}).",
                        attemptCount, event.id());
            } else {
                logger.warn("Falha na indexação RAG; nova tentativa agendada (evento {}, tentativa {}).",
                        event.id(), attemptCount);
            }
        }
    }

    private long backoffSeconds(int attemptCount) {
        return Math.min(BASE_RETRY_SECONDS * (1L << Math.min(attemptCount, 20)), MAX_BACKOFF_SECONDS);
    }
}