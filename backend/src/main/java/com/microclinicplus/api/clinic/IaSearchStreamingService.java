package com.microclinicplus.api.clinic;

import static com.microclinicplus.api.clinic.ClinicContracts.RagCandidateResponse;
import static com.microclinicplus.api.clinic.ClinicContracts.SemanticHistoryCandidate;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import reactor.core.Disposable;

@Service
public class IaSearchStreamingService implements AutoCloseable {

    private static final int CANDIDATE_LIMIT = 30;
    private static final int CONTEXT_LIMIT = 5;
    private static final String NO_HISTORY_MESSAGE = "Não há registros anteriores sobre a questão.";
    private static final String STREAM_ERROR_MESSAGE = "Não foi possível concluir a busca do histórico clínico.";
    private static final String STREAM_TIMEOUT_MESSAGE = "A busca do histórico clínico excedeu o tempo limite.";

    private final ClinicService clinicService;
    private final RagServiceClient ragServiceClient;
    private final ClinicalChunkFtsRepository ftsRepository;
    private final RrfRankerService rrfRanker;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final long timeoutMillis;

    public IaSearchStreamingService(
            ClinicService clinicService,
            RagServiceClient ragServiceClient,
            ClinicalChunkFtsRepository ftsRepository,
            RrfRankerService rrfRanker,
            @Value("${app.ia-search.stream.timeout:120000}") long timeoutMillis) {
        this.clinicService = clinicService;
        this.ragServiceClient = ragServiceClient;
        this.ftsRepository = ftsRepository;
        this.rrfRanker = rrfRanker;
        this.timeoutMillis = timeoutMillis;
    }

    public SseEmitter stream(long patientId, String question, String actorEmail, String ip) {
        ClinicService.HistorySearchContext context =
                clinicService.authorizeHistorySearch(patientId, actorEmail, ip);
        List<Long> authorizedRecordIds = clinicService.authorizedHistoryRecordIds(context);
        SseEmitter emitter = createEmitter();
        SearchOperation operation = startRetrieval(context, question, authorizedRecordIds);
        AtomicBoolean terminated = new AtomicBoolean();
        emitter.onCompletion(() -> cancel(operation, terminated));
        emitter.onTimeout(() -> sendError(emitter, operation, terminated, STREAM_TIMEOUT_MESSAGE));
        emitter.onError(error -> cancel(operation, terminated));

        operation.fusedCandidates().thenAcceptAsync(candidates -> {
            if (terminated.get()) {
                return;
            }
            ClinicService.HistorySearchPreparation preparation =
                    clinicService.hydrateAuthorizedHistoryChunks(context, candidates);
            if (preparation.chunks().isEmpty()) {
                sendToken(emitter, NO_HISTORY_MESSAGE, operation, terminated);
                sendCompletion(emitter, preparation.sources(), operation, terminated);
                return;
            }
            Disposable upstream = ragServiceClient.streamSynthesis(patientId, question, preparation.chunks())
                    .subscribe(
                            fragment -> sendToken(emitter, fragment, operation, terminated),
                            error -> sendError(emitter, operation, terminated, STREAM_ERROR_MESSAGE),
                            () -> sendCompletion(emitter, preparation.sources(), operation, terminated));
            operation.setUpstream(upstream);
        }, executor).exceptionally(error -> {
            sendError(emitter, operation, terminated, STREAM_ERROR_MESSAGE);
            return null;
        });
        return emitter;
    }

    SseEmitter createEmitter() {
        return new SseEmitter(timeoutMillis);
    }

    CompletableFuture<List<RrfRankerService.CandidateChunk>> retrieveFusedCandidates(
            ClinicService.HistorySearchContext context, String question) {
        return startRetrieval(context, question, clinicService.authorizedHistoryRecordIds(context))
                .fusedCandidates();
    }

    private SearchOperation startRetrieval(
            ClinicService.HistorySearchContext context, String question, List<Long> authorizedRecordIds) {
        if (authorizedRecordIds.isEmpty()) {
            CompletableFuture<List<RrfRankerService.CandidateChunk>> emptyResults =
                    CompletableFuture.completedFuture(List.of());
            CancellableTask<List<RrfRankerService.CandidateChunk>> emptyTask =
                    new CancellableTask<>(emptyResults, emptyResults);
            return new SearchOperation(emptyTask, emptyTask, emptyResults);
        }
        CancellableTask<List<RrfRankerService.CandidateChunk>> dense = submit(
                () -> denseCandidates(context.patientId(), question, authorizedRecordIds));
        CancellableTask<List<RrfRankerService.CandidateChunk>> sparse = submit(
                () -> sparseCandidates(context.patientId(), question));
        CompletableFuture<List<RrfRankerService.CandidateChunk>> fused =
                dense.result().thenCombine(sparse.result(), (denseRank, sparseRank) -> {
            List<RrfRankerService.CandidateChunk> allCandidates = Stream.concat(denseRank.stream(), sparseRank.stream())
                    .distinct()
                    .toList();
            Set<RrfRankerService.CandidateChunk> authorized = new HashSet<>(
                    clinicService.filterAuthorizedHistoryCandidates(context, allCandidates));
            List<RrfRankerService.CandidateChunk> authorizedDense = denseRank.stream()
                    .filter(authorized::contains)
                    .toList();
            List<RrfRankerService.CandidateChunk> authorizedSparse = sparseRank.stream()
                    .filter(authorized::contains)
                    .toList();
            return rrfRanker.fuseRrf(authorizedDense, authorizedSparse, CONTEXT_LIMIT);
        });
        return new SearchOperation(dense, sparse, fused);
    }

    private <T> CancellableTask<T> submit(Callable<T> task) {
        CompletableFuture<T> result = new CompletableFuture<>();
        Future<?> submitted = executor.submit(() -> {
            try {
                result.complete(task.call());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return new CancellableTask<>(result, submitted);
    }

    private List<RrfRankerService.CandidateChunk> denseCandidates(
            long patientId, String question, List<Long> authorizedRecordIds) {
        RagCandidateResponse response = ragServiceClient.retrieveCandidates(patientId, question, authorizedRecordIds);
        List<SemanticHistoryCandidate> candidates = response == null ? null : response.candidatos();
        if (candidates == null) {
            return List.of();
        }
        List<RrfRankerService.CandidateChunk> valid = new ArrayList<>();
        Set<RrfRankerService.CandidateChunk> seen = new HashSet<>();
        for (SemanticHistoryCandidate candidate : candidates) {
            if (candidate == null || candidate.prontuarioId() == null || candidate.prontuarioId() <= 0
                    || candidate.chunkIndex() == null || candidate.chunkIndex() < 0) {
                continue;
            }
            RrfRankerService.CandidateChunk key = new RrfRankerService.CandidateChunk(
                    candidate.prontuarioId(), candidate.chunkIndex());
            if (seen.add(key)) {
                valid.add(key);
                if (valid.size() == CANDIDATE_LIMIT) {
                    break;
                }
            }
        }
        return List.copyOf(valid);
    }

    private List<RrfRankerService.CandidateChunk> sparseCandidates(long patientId, String question) {
        return ftsRepository.search(patientId, question, CANDIDATE_LIMIT).stream()
                .filter(candidate -> candidate != null && candidate.prontuarioId() > 0 && candidate.chunkIndex() >= 0)
                .distinct()
                .limit(CANDIDATE_LIMIT)
                .toList();
    }

    private static void sendToken(
            SseEmitter emitter,
            String fragment,
            SearchOperation operation,
            AtomicBoolean terminated) {
        if (terminated.get()) {
            return;
        }
        try {
            emitter.send(SseEmitter.event().name("token").data(fragment));
        } catch (IOException | IllegalStateException exception) {
            cancel(operation, terminated);
            emitter.completeWithError(exception);
        }
    }

    private static void sendCompletion(
            SseEmitter emitter,
            List<ClinicContracts.SemanticHistorySource> sources,
            SearchOperation operation,
            AtomicBoolean terminated) {
        if (!terminated.compareAndSet(false, true)) {
            return;
        }
        try {
            emitter.send(SseEmitter.event().name("sources").data(sources));
            emitter.send(SseEmitter.event().name("complete").data("complete"));
            emitter.complete();
        } catch (IOException | IllegalStateException exception) {
            cancel(operation, terminated);
            emitter.completeWithError(exception);
        }
    }

    private static void sendError(
            SseEmitter emitter,
            SearchOperation operation,
            AtomicBoolean terminated,
            String message) {
        if (!terminated.compareAndSet(false, true)) {
            return;
        }
        operation.cancel();
        try {
            emitter.send(SseEmitter.event().name("error").data(message));
            emitter.complete();
        } catch (IOException | IllegalStateException exception) {
            emitter.completeWithError(exception);
        }
    }

    private static void cancel(SearchOperation operation, AtomicBoolean terminated) {
        terminated.set(true);
        operation.cancel();
    }

    @Override
    public void close() {
        executor.close();
    }

    private record CancellableTask<T>(CompletableFuture<T> result, Future<?> submitted) {

        void cancel() {
            submitted.cancel(true);
            result.cancel(true);
        }
    }

    private static final class SearchOperation {

        private final CancellableTask<List<RrfRankerService.CandidateChunk>> denseCandidates;
        private final CancellableTask<List<RrfRankerService.CandidateChunk>> sparseCandidates;
        private final CompletableFuture<List<RrfRankerService.CandidateChunk>> fusedCandidates;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicReference<Disposable> upstream = new AtomicReference<>();

        private SearchOperation(
                CancellableTask<List<RrfRankerService.CandidateChunk>> denseCandidates,
                CancellableTask<List<RrfRankerService.CandidateChunk>> sparseCandidates,
                CompletableFuture<List<RrfRankerService.CandidateChunk>> fusedCandidates) {
            this.denseCandidates = denseCandidates;
            this.sparseCandidates = sparseCandidates;
            this.fusedCandidates = fusedCandidates;
        }

        CompletableFuture<List<RrfRankerService.CandidateChunk>> fusedCandidates() {
            return fusedCandidates;
        }

        void setUpstream(Disposable subscription) {
            if (cancelled.get() || !upstream.compareAndSet(null, subscription)) {
                subscription.dispose();
                return;
            }
            if (cancelled.get()) {
                Disposable active = upstream.getAndSet(null);
                if (active != null) {
                    active.dispose();
                }
            }
        }

        void cancel() {
            if (!cancelled.compareAndSet(false, true)) {
                return;
            }
            denseCandidates.cancel();
            sparseCandidates.cancel();
            fusedCandidates.cancel(true);
            Disposable active = upstream.getAndSet(null);
            if (active != null) {
                active.dispose();
            }
        }
    }
}