package com.microclinicplus.api.clinic;

import static com.microclinicplus.api.clinic.ClinicContracts.RagCandidateResponse;
import static com.microclinicplus.api.clinic.ClinicContracts.RagSynthesisRequest;
import static com.microclinicplus.api.clinic.ClinicContracts.RagSynthesisResponse;
import static com.microclinicplus.api.clinic.ClinicContracts.SemanticHistoryChunk;
import static com.microclinicplus.api.clinic.ClinicContracts.SemanticHistorySearchRequest;

import java.util.List;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RagServiceClient {

    private final RestClient restClient;
    private final String internalToken;
    private final RagServiceResilience resilience;

    public RagServiceClient(
            RestClient.Builder builder,
            @Value("${app.rag.service-url}") String serviceUrl,
            @Value("${app.rag.internal-token:}") String internalToken,
            RagServiceResilience resilience) {
        this.restClient = builder.clone()
                .baseUrl(serviceUrl)
                .requestInterceptor(new CorrelationIdInterceptor())
                .build();
        this.internalToken = internalToken;
        this.resilience = resilience;
    }

    public RagCandidateResponse retrieveCandidates(long patientId, String question) {
        requireInternalToken();
        return resilient("retrieveCandidates", () -> {
            RagCandidateResponse response = restClient.post()
                    .uri("/internal/v1/pacientes/{patientId}/ia-candidates", patientId)
                    .header("X-Internal-Token", internalToken)
                    .body(new SemanticHistorySearchRequest(question))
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