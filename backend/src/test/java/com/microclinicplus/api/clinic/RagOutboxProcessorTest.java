package com.microclinicplus.api.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

class RagOutboxProcessorTest {

    private static final UUID EVENT_ID = UUID.fromString("a30df311-44a0-491f-a738-1f54f8edcc35");

    private final RagOutboxRepository repository = mock(RagOutboxRepository.class);
    private final RagServiceClient ragServiceClient = mock(RagServiceClient.class);
    private final ClinicService clinicService = mock(ClinicService.class);
    private final ObjectMapper objectMapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .build();
    private final MedicalDataCipher cipher = new MedicalDataCipher(
            Base64.getEncoder().encodeToString(new byte[32]));
    private RagOutboxProcessor processor;

    @BeforeEach
    void setUp() {
        processor = new RagOutboxProcessor(repository, ragServiceClient, objectMapper, cipher, clinicService);
    }

    @Test
    void retriesTemporaryFailureAndCompletesEventOnSecondAttempt() throws Exception {
        RagIndexRequest request = request();
        RagOutboxEvent firstAttempt = event(request, 0);
        RagOutboxEvent secondAttempt = event(request, 1);
        when(repository.claimNextEvent()).thenReturn(
                Optional.of(firstAttempt), Optional.empty(), Optional.of(secondAttempt), Optional.empty());
        doThrow(new RestClientException("temporary upstream failure"))
                .doNothing()
                .when(ragServiceClient).index(request);

        Instant beforeProcessing = Instant.now();
        processor.processPendingEvents();

        org.mockito.ArgumentCaptor<Instant> retryAt = org.mockito.ArgumentCaptor.forClass(Instant.class);
        verify(repository).recordFailure(
                eq(EVENT_ID), eq(1), eq("RestClientException"), retryAt.capture(), eq(false));
        assertThat(retryAt.getValue())
                .isBetween(beforeProcessing.plusSeconds(20), Instant.now().plusSeconds(20));

        processor.processPendingEvents();

        verify(ragServiceClient, org.mockito.Mockito.times(2)).index(request);
        verify(repository).markCompleted(EVENT_ID);
    }

    @Test
    void movesEventToDeadLetterQueueAfterMaximumAttempts() throws Exception {
        when(repository.claimNextEvent()).thenReturn(Optional.of(event(request(), 4)), Optional.empty());
        doThrow(new RestClientException("upstream unavailable")).when(ragServiceClient).index(request());

        processor.processPendingEvents();

        verify(repository).recordFailure(
                eq(EVENT_ID), eq(5), eq("RestClientException"), isNull(), eq(true));
    }

    @Test
    void loadsBackfillSnapshotFromClinicServiceWithoutDecryptingOutboxPayload() throws Exception {
        RagIndexRequest request = request();
        RagOutboxEvent event = new RagOutboxEvent(EVENT_ID, "PRONTUARIO", "42", "BACKFILL", 0, 5);
        when(repository.claimNextEvent()).thenReturn(Optional.of(event), Optional.empty());
        when(clinicService.ragIndexRequestForBackfill(42L)).thenReturn(request);

        processor.processPendingEvents();

        verify(clinicService).ragIndexRequestForBackfill(42L);
        verify(ragServiceClient).index(request);
        verify(repository).markCompleted(EVENT_ID);
    }

    @Test
    void fillsProntuarioIdOnLegacyOutboxPayloads() throws Exception {
        String legacyPayload = """
                {"pacienteId":7,"consultaId":42,"dataConsulta":"2026-12-12","medicoNome":"Dra. Teste",
                "queixaPrincipal":"Queixa","anamnese":"Anamnese","exameFisico":null,
                "diagnosticoCid10":"R51","condutaMedica":"Conduta",
                "prescricoes":[],"exames":[],"adendos":[]}
                """;
        when(repository.claimNextEvent()).thenReturn(
                Optional.of(new RagOutboxEvent(EVENT_ID, "PRONTUARIO", "42", cipher.encrypt(legacyPayload), 0, 5)),
                Optional.empty());

        processor.processPendingEvents();

        org.mockito.ArgumentCaptor<RagIndexRequest> request =
                org.mockito.ArgumentCaptor.forClass(RagIndexRequest.class);
        verify(ragServiceClient).index(request.capture());
        assertThat(request.getValue().prontuarioId()).isEqualTo(42L);
    }

    private RagOutboxEvent event(RagIndexRequest request, int attemptCount) throws Exception {
        String json = objectMapper.writeValueAsString(request);
        return new RagOutboxEvent(EVENT_ID, "PRONTUARIO", "42", cipher.encrypt(json), attemptCount, 5);
    }

    private RagIndexRequest request() {
        return new RagIndexRequest(
                42L, 7L, 42L, LocalDate.of(2026, 12, 12), "Dra. Teste", "Queixa", "Anamnese", null,
                "R51", "Conduta", List.of(), List.of(), List.of());
    }
}