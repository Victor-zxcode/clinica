package com.microclinicplus.api.clinic;

import static com.microclinicplus.api.clinic.ClinicContracts.SemanticHistorySearchRequest;
import static com.microclinicplus.api.clinic.ClinicContracts.SemanticHistorySearchResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RagServiceClient {

    private static final Logger logger = LoggerFactory.getLogger(RagServiceClient.class);

    private final RestClient restClient;
    private final String internalToken;

    public RagServiceClient(
            RestClient.Builder builder,
            @Value("${app.rag.service-url}") String serviceUrl,
            @Value("${app.rag.internal-token:}") String internalToken) {
        this.restClient = builder.baseUrl(serviceUrl).build();
        this.internalToken = internalToken;
    }

    public SemanticHistorySearchResponse search(long patientId, String question) {
        requireInternalToken();
        try {
            SemanticHistorySearchResponse response = restClient.post()
                    .uri("/internal/v1/pacientes/{patientId}/ia-search", patientId)
                    .header("X-Internal-Token", internalToken)
                    .body(new SemanticHistorySearchRequest(question))
                    .retrieve()
                    .body(SemanticHistorySearchResponse.class);
            if (response == null) {
                throw new RestClientException("Resposta vazia do serviço RAG.");
            }
            return response;
        } catch (HttpClientErrorException.BadRequest exception) {
            logger.info("A pergunta foi rejeitada pelo serviço RAG para paciente {}.", patientId);
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A pergunta clínica não pôde ser validada. Reformule sua mensagem.",
                    exception);
        } catch (RestClientException exception) {
            logger.warn("Falha ao consultar serviço RAG para paciente {}: {} ({})",
                    patientId, exception.getClass().getSimpleName(), exception.getMessage());
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "O assistente de histórico está indisponível.", exception);
        }
    }

    public void index(RagIndexRequest request) {
        requireInternalToken();
        restClient.post()
                .uri("/internal/v1/prontuarios/embeddings")
                .header("X-Internal-Token", internalToken)
                .body(request)
                .retrieve()
                .toBodilessEntity();
    }

    private void requireInternalToken() {
        if (internalToken == null || internalToken.isBlank()) {
            throw new IllegalStateException("O segredo de comunicação do serviço RAG não foi configurado.");
        }
    }
}