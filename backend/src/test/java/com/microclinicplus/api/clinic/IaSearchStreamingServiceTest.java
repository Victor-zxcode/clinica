package com.microclinicplus.api.clinic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import com.microclinicplus.api.auth.Role;
import com.microclinicplus.api.clinic.ClinicContracts.RagCandidateResponse;
import com.microclinicplus.api.clinic.ClinicContracts.SemanticHistoryCandidate;
import com.microclinicplus.api.clinic.ClinicContracts.SemanticHistoryChunk;
import com.microclinicplus.api.clinic.ClinicContracts.SemanticHistorySource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.server.ResponseStatusException;

import reactor.core.publisher.Flux;

class IaSearchStreamingServiceTest {

    private final ClinicService clinicService = mock(ClinicService.class);
    private final RagServiceClient ragServiceClient = mock(RagServiceClient.class);
    private final ClinicalChunkFtsRepository ftsRepository = mock(ClinicalChunkFtsRepository.class);
    private final RecordingSseEmitter recordingEmitter = new RecordingSseEmitter();
    private final IaSearchStreamingService streamingService = new IaSearchStreamingService(
            clinicService, ragServiceClient, ftsRepository, new RrfRankerService(), 60_000) {
        @Override
        SseEmitter createEmitter() {
            return recordingEmitter;
        }
    };

    @AfterEach
    void closeExecutor() {
        streamingService.close();
    }

    @Test
    void denseAndSparseRetrievalOverlapAndFuseDeterministically() throws Exception {
        ClinicService.HistorySearchContext context =
                new ClinicService.HistorySearchContext(42, 7, Role.ROLE_ADMIN);
        RrfRankerService.CandidateChunk denseOnly = new RrfRankerService.CandidateChunk(10, 0);
        RrfRankerService.CandidateChunk overlap = new RrfRankerService.CandidateChunk(20, 1);
        RrfRankerService.CandidateChunk sparseOnly = new RrfRankerService.CandidateChunk(30, 2);
        List<Long> authorizedRecordIds = List.of(10L, 20L, 30L);
        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);

        when(clinicService.authorizedHistoryRecordIds(context)).thenReturn(authorizedRecordIds);
        when(ragServiceClient.retrieveCandidates(42, "question", authorizedRecordIds)).thenAnswer(invocation -> {
            awaitConcurrentRelease(started, release);
            return new RagCandidateResponse(List.of(
                    new SemanticHistoryCandidate(denseOnly.prontuarioId(), denseOnly.chunkIndex()),
                    new SemanticHistoryCandidate(overlap.prontuarioId(), overlap.chunkIndex())));
        });
        when(ftsRepository.search(42, "question", 30)).thenAnswer(invocation -> {
            awaitConcurrentRelease(started, release);
            return List.of(overlap, sparseOnly);
        });
        when(clinicService.filterAuthorizedHistoryCandidates(eq(context), anyList()))
                .thenAnswer(invocation -> invocation.getArgument(1));

        var fusedCandidates = streamingService.retrieveFusedCandidates(context, "question");
        assertTrue(started.await(1, TimeUnit.SECONDS), "Dense and sparse calls did not overlap");
        long startNanos = System.nanoTime();
        Thread.sleep(200);
        release.countDown();
        List<RrfRankerService.CandidateChunk> result = fusedCandidates.get(2, TimeUnit.SECONDS);
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        assertTrue(elapsedMillis < 250, "Parallel 200 ms lookups took " + elapsedMillis + " ms");
        org.assertj.core.api.Assertions.assertThat(result).containsExactly(overlap, denseOnly, sparseOnly);
    }

    @Test
    void rejectsUnauthorizedActorBeforeStartingEitherRetrieval() {
        when(clinicService.authorizeHistorySearch(42, "doctor@example.test", "127.0.0.1"))
                .thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN));

        assertThrows(ResponseStatusException.class,
                () -> streamingService.stream(42, "question", "doctor@example.test", "127.0.0.1"));

        verifyNoInteractions(ragServiceClient, ftsRepository);
    }

    @Test
    void emptyAuthorizedRecordListSkipsDenseAndSparseRetrieval() throws Exception {
        ClinicService.HistorySearchContext context =
                new ClinicService.HistorySearchContext(42, 7, Role.ROLE_ADMIN);
        when(clinicService.authorizedHistoryRecordIds(context)).thenReturn(List.of());

        List<RrfRankerService.CandidateChunk> candidates =
                streamingService.retrieveFusedCandidates(context, "question").get(1, TimeUnit.SECONDS);

        assertTrue(candidates.isEmpty());
        verifyNoInteractions(ragServiceClient, ftsRepository);
    }

    @Test
    void streamsTokensThenSourcesAndCompletion() throws Exception {
        String question = "question";
        ClinicService.HistorySearchContext context =
                new ClinicService.HistorySearchContext(42, 7, Role.ROLE_ADMIN);
        RrfRankerService.CandidateChunk candidate = new RrfRankerService.CandidateChunk(10, 0);
        stubAuthorizedHistory(context, candidate, question);
        when(ragServiceClient.streamSynthesis(eq(42L), eq(question), anyList()))
                .thenReturn(Flux.just("first fragment", "second fragment"));

        streamingService.stream(42, question, "admin@example.test", "127.0.0.1");

        assertTrue(recordingEmitter.terminalEvent.await(2, TimeUnit.SECONDS));
        assertEquals(List.of("token", "token", "sources", "complete"), recordingEmitter.eventNames());
        assertTrue(recordingEmitter.events.get(0).contains("first fragment"));
        assertTrue(recordingEmitter.events.get(1).contains("second fragment"));
        assertTrue(recordingEmitter.events.get(2).contains("Dra. Teste"));
        assertFalse(recordingEmitter.events.toString().contains("authorized chunk text"));
    }

    @Test
    void sanitizesStreamingFailuresBeforeSendingThemToTheBrowser() throws Exception {
        String question = "question";
        ClinicService.HistorySearchContext context =
                new ClinicService.HistorySearchContext(42, 7, Role.ROLE_ADMIN);
        RrfRankerService.CandidateChunk candidate = new RrfRankerService.CandidateChunk(10, 0);
        stubAuthorizedHistory(context, candidate, question);
        when(ragServiceClient.streamSynthesis(eq(42L), eq(question), anyList()))
                .thenReturn(Flux.error(new IllegalStateException("private clinical context")));

        streamingService.stream(42, question, "admin@example.test", "127.0.0.1");

        assertTrue(recordingEmitter.terminalEvent.await(2, TimeUnit.SECONDS));
        assertEquals(List.of("error"), recordingEmitter.eventNames());
        assertTrue(recordingEmitter.events.getFirst().contains("Não foi possível concluir a busca"));
        assertFalse(recordingEmitter.events.toString().contains("private clinical context"));
    }

    private void stubAuthorizedHistory(
            ClinicService.HistorySearchContext context,
            RrfRankerService.CandidateChunk candidate,
            String question) {
        SemanticHistorySource source = new SemanticHistorySource(99, LocalDate.of(2026, 12, 16), "Dra. Teste");
        when(clinicService.authorizeHistorySearch(42, "admin@example.test", "127.0.0.1")).thenReturn(context);
        List<Long> authorizedRecordIds = List.of(candidate.prontuarioId());
        when(clinicService.authorizedHistoryRecordIds(context)).thenReturn(authorizedRecordIds);
        when(ragServiceClient.retrieveCandidates(42, question, authorizedRecordIds)).thenReturn(new RagCandidateResponse(List.of(
                new SemanticHistoryCandidate(candidate.prontuarioId(), candidate.chunkIndex()))));
        when(ftsRepository.search(42, question, 30)).thenReturn(List.of());
        when(clinicService.filterAuthorizedHistoryCandidates(eq(context), anyList()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(clinicService.hydrateAuthorizedHistoryChunks(context, List.of(candidate))).thenReturn(
                new ClinicService.HistorySearchPreparation(
                        List.of(new SemanticHistoryChunk("authorized chunk text")), List.of(source)));
    }

    private static void awaitConcurrentRelease(CountDownLatch started, CountDownLatch release)
            throws InterruptedException {
        started.countDown();
        assertTrue(release.await(2, TimeUnit.SECONDS), "Parallel retrieval release timed out");
    }

    private static final class RecordingSseEmitter extends SseEmitter {

        private final List<String> events = new CopyOnWriteArrayList<>();
        private final CountDownLatch terminalEvent = new CountDownLatch(1);

        @Override
        public synchronized void send(SseEventBuilder builder) throws IOException {
            String event = builder.build().stream()
                    .map(DataWithMediaType::getData)
                    .map(String::valueOf)
                    .collect(Collectors.joining());
            events.add(event);
            if (event.contains("event:complete") || event.contains("event:error")) {
                terminalEvent.countDown();
            }
        }

        private List<String> eventNames() {
            return events.stream()
                    .map(event -> event.lines()
                            .filter(line -> line.startsWith("event:"))
                            .map(line -> line.substring("event:".length()))
                            .findFirst()
                            .orElse(""))
                    .toList();
        }
    }
}