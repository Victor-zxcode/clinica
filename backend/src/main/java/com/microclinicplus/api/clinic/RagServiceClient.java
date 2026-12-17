package com.microclinicplus.api.clinic;

import static com.microclinicplus.api.clinic.ClinicContracts.RagCandidateResponse;
import static com.microclinicplus.api.clinic.ClinicContracts.RagSynthesisRequest;
import static com.microclinicplus.api.clinic.ClinicContracts.RagSynthesisResponse;
import static com.microclinicplus.api.clinic.ClinicContracts.SemanticHistoryChunk;
import static com.microclinicplus.api.clinic.ClinicContracts.RagCandidateRequest;

import java.util.List;
import java.util.UUID;
import java.time.Duration;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;

import reactor.core.publisher.Flux;
import reactor.util.retry.Retry;

@Service
public class RagServiceClient {

    private static final int STREAM_CONNECTION_RETRIES = 2;
    private static final Pattern VALID_CORRELATION_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    private final RestClient restClient;
    private final WebClient streamingWebClient;
    private final String internalToken;
    private final RagServiceResilience resilience;

    public RagServiceClient(
            RestClient.Builder builder,
            WebClient ragStreamingWebClient,
            @Value("${app.rag.service-url}") String serviceUrl,
            @Value("${app.rag.internal-token:}") String internalToken,
            RagServiceResilience resilience) {
        this.restClient = builder.clone()
                .baseUrl(serviceUrl)
                .requestInterceptor(new CorrelationIdInterceptor())
                .build();
        this.streamingWebClient = ragStreamingWebClient;
        this.internalToken = internalToken;
        this.resilience = resilience;
    }

    public RagCandidateResponse retrieveCandidates(long patientId, String question, List<Long> prontuarioIds) {
        if (prontuarioIds == null || prontuarioIds.isEmpty()) {
            return new RagCandidateResponse(List.of());
        }
        requireInternalToken();
        if (prontuarioIds.size() > ClinicContracts.MAX_AUTHORIZED_RECORD_IDS
                || prontuarioIds.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new IllegalArgumentException("A lista de prontuários autorizados é inválida.");
        }
        return resilient("retrieveCandidates", () -> {
            RagCandidateResponse response = restClient.post()
                    .uri("/internal/v1/pacientes/{patientId}/ia-candidates", patientId)
                    .header("X-Internal-Token", internalToken)
                    .body(new RagCandidateRequest(question, List.copyOf(prontuarioIds)))
                    .retrieve()
                    .body(RagCandidateResponse.class);
            if (response == null || response.candidatos() == null) {
                throw new RestClientException("Resposta vazia do serviço RAG.");
            }
            return response;
        });
    }

    public RagSynthesisResponse synthesize(
            long patientId, String question, List<SemanticHistoryChunk> chunks) {
        requireInternalToken();
        return resilient("synthesize", () -> {
            RagSynthesisResponse response = restClient.post()
                    .uri("/internal/v1/ia-synthesis")
                    .header("X-Internal-Token", internalToken)
                    .body(new RagSynthesisRequest(question, chunks))
                    .retrieve()
                    .body(RagSynthesisResponse.class);
            if (response == null || response.resposta() == null) {
                throw new RestClientException("Resposta vazia do serviço RAG.");
            }
            return response;
        });
    }

    public Flux<String> streamSynthesis(
            long patientId, String question, List<SemanticHistoryChunk> chunks) {
        requireInternalToken();
        String correlationId = MDC.get(CorrelationIdInterceptor.MDC_KEY);
        if (correlationId == null || !VALID_CORRELATION_ID.matcher(correlationId).matches()) {
            correlationId = UUID.randomUUID().toString();
        }
        AtomicBoolean fragmentEmitted = new AtomicBoolean();
        return streamingWebClient.post()
                .uri("/internal/v1/ia-synthesis/stream")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .header("X-Internal-Token", internalToken)
                .header(CorrelationIdInterceptor.CORRELATION_ID_HEADER, correlationId)
                .bodyValue(new RagSynthesisRequest(question, chunks))
                .retrieve()
                .bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {})
                .map(ServerSentEvent::data)
                .filter(fragment -> fragment != null)
                .doOnNext(fragment -> fragmentEmitted.set(true))
                .retryWhen(Retry.backoff(STREAM_CONNECTION_RETRIES, Duration.ofMillis(100))
                        .filter(failure -> !fragmentEmitted.get()
                                && failure instanceof WebClientRequestException));
    }

    public void index(RagIndexRequest request) {
        requireInternalToken();
        try {
            restClient.post()
                    .uri("/internal/v1/prontuarios/embeddings")
                    .header("X-Internal-Token", internalToken)
                    .body(request)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException exception) {
            throw new RagServiceUnavailableException();
        }
    }

    private <T> T resilient(String operation, Supplier<T> request) {
        try {
            return resilience.execute(operation, () -> {
                try {
                    return request.get();
                } catch (HttpClientErrorException.BadRequest exception) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "A pergunta clínica não pôde ser validada. Reformule sua mensagem.");
                } catch (HttpClientErrorException exception) {
                    throw new ResponseStatusException(
                            HttpStatus.SERVICE_UNAVAILABLE, RagServiceResilience.UNAVAILABLE_MESSAGE);
                } catch (RestClientException exception) {
                    throw new RagServiceUnavailableException();
                }
            });
        } catch (RagServiceUnavailableException exception) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, RagServiceResilience.UNAVAILABLE_MESSAGE);
        }
    }

    private void requireInternalToken() {
        if (internalToken == null || internalToken.isBlank()) {
            throw new IllegalStateException("O segredo de comunicação do serviço RAG não foi configurado.");
        }
    }
}