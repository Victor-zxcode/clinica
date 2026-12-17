package com.clinica.rag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.response.ChatModelStreamingEvent;
import dev.langchain4j.model.chat.response.PartialResponse;
import io.quarkus.test.InjectMock;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.test.junit.QuarkusTest;
import io.smallrye.mutiny.Multi;
import jakarta.inject.Inject;

@QuarkusTest
class HistoricoPacienteStreamingResourceTest {

    @TestHTTPResource("/internal/v1/ia-synthesis/stream")
    URI synthesisStreamEndpoint;

    @InjectMock
    StreamingChatModel streamingChatModel;

    @InjectMock
    ClinicoInputGuardrail inputGuardrail;

    @Inject
    ObjectMapper objectMapper;

    @Test
    void requiresInternalTokenAndEmitsIncrementalSseFragmentsWithoutContext() throws Exception {
        String context = "Clinical context that must remain private.";
        when(streamingChatModel.chat(anyList())).thenReturn(Multi.<ChatModelStreamingEvent>createFrom().items(
                new PartialResponse("Resposta "), new PartialResponse("incremental.")));

        assertEquals(401, postSynthesisStream("Qual é a conduta?", context, null).statusCode());
        HttpResponse<String> response = postSynthesisStream(
                "Qual é a conduta?", context, "test-internal-token");

        assertEquals(200, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("text/event-stream"));
        List<String> fragments = response.body().lines()
                .filter(line -> line.startsWith("data:"))
                .map(line -> line.substring("data:".length()))
                .toList();
        assertEquals(List.of("Resposta ", "incremental."), fragments);
        assertFalse(response.body().contains(context), response.body());
        verify(inputGuardrail).validate("Qual é a conduta?");
    }

    private HttpResponse<String> postSynthesisStream(String question, String context, String token) throws Exception {
        RagContracts.SynthesisRequest synthesisRequest = new RagContracts.SynthesisRequest(
                question, List.of(new RagContracts.HydratedChunk(context)));
        HttpRequest.Builder request = HttpRequest.newBuilder(synthesisStreamEndpoint)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(synthesisRequest)));
        if (token != null) {
            request.header("X-Internal-Token", token);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}