package com.microclinicplus.api.clinic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;

import com.microclinicplus.api.clinic.ClinicContracts.RagCandidateResponse;
import com.microclinicplus.api.clinic.ClinicContracts.RagSynthesisResponse;
import com.microclinicplus.api.clinic.ClinicContracts.SemanticHistoryChunk;

@SpringBootTest(
        classes = RagServiceResilienceIntegrationTest.TestApplication.class,
        properties = {
                "app.rag.service-url=http://localhost:8081",
                "app.rag.internal-token=test-internal-token",
                "spring.flyway.enabled=false",
                "resilience4j.circuitbreaker.instances.ragService.sliding-window-size=4",
                "resilience4j.circuitbreaker.instances.ragService.minimum-number-of-calls=4",
                "resilience4j.retry.instances.ragService.wait-duration=1ms",
                "resilience4j.retry.instances.ragService.exponential-max-wait-duration=2ms"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class RagServiceResilienceIntegrationTest {

    private static MockRestServiceServer server;

    @Autowired
    private RagServiceClient ragServiceClient;

    @AfterEach
    void reset() {
        MDC.clear();
        server.reset();
    }

    @Test
    void retriesTransient503ThenOpensCircuitAndReturnsSanitized503() {
        String endpoint = "http://localhost:8081/internal/v1/pacientes/17/ia-candidates";
        MDC.put(CorrelationIdInterceptor.MDC_KEY, "resilience-test-id");
        server.expect(once(), requestTo(endpoint))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(CorrelationIdInterceptor.CORRELATION_ID_HEADER, "resilience-test-id"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).body("patient: private clinical text"));
        server.expect(once(), requestTo(endpoint))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(CorrelationIdInterceptor.CORRELATION_ID_HEADER, "resilience-test-id"))
                .andRespond(withSuccess("{\"candidatos\":[]}", org.springframework.http.MediaType.APPLICATION_JSON));
        server.expect(times(9), requestTo(endpoint))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(CorrelationIdInterceptor.CORRELATION_ID_HEADER, "resilience-test-id"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).body("PHI must never be logged"));

        RagCandidateResponse recovered = ragServiceClient.retrieveCandidates(17, "Quais alergias?", java.util.List.of(5L));
        assertEquals(0, recovered.candidatos().size());

        for (int attempt = 0; attempt < 3; attempt++) {
            ResponseStatusException unavailable = assertThrows(
                    ResponseStatusException.class,
                    () -> ragServiceClient.retrieveCandidates(17, "Quais alergias?", java.util.List.of(5L)));
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unavailable.getStatusCode());
            assertEquals(RagServiceResilience.UNAVAILABLE_MESSAGE, unavailable.getReason());
        }

        ResponseStatusException openCircuit = assertThrows(
                ResponseStatusException.class,
                () -> ragServiceClient.retrieveCandidates(17, "Quais alergias?", java.util.List.of(5L)));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, openCircuit.getStatusCode());
        assertEquals(RagServiceResilience.UNAVAILABLE_MESSAGE, openCircuit.getReason());
        server.verify();
    }

    @Test
    void retriesTransient503DuringSynthesis() {
        String endpoint = "http://localhost:8081/internal/v1/ia-synthesis";
        MDC.put(CorrelationIdInterceptor.MDC_KEY, "synthesis-correlation-id");
        server.expect(once(), requestTo(endpoint))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(CorrelationIdInterceptor.CORRELATION_ID_HEADER, "synthesis-correlation-id"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).body("sensitive response content"));
        server.expect(once(), requestTo(endpoint))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(CorrelationIdInterceptor.CORRELATION_ID_HEADER, "synthesis-correlation-id"))
                .andRespond(withSuccess("{\"resposta\":\"Alergia registrada.\"}",
                        org.springframework.http.MediaType.APPLICATION_JSON));

        RagSynthesisResponse result = ragServiceClient.synthesize(
                17, "Quais alergias?", java.util.List.of(new SemanticHistoryChunk("Alergia a amoxicilina.")));

        assertEquals("Alergia registrada.", result.resposta());
        server.verify();
    }

    @SpringBootConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @Import({RagServiceClient.class, RagServiceResilience.class})
    static class TestApplication {

        @Bean
        @Primary
        RestClient.Builder testRestClientBuilder() {
            RestClient.Builder builder = RestClient.builder();
            server = MockRestServiceServer.bindTo(builder).build();
            return builder;
        }

        @Bean
        WebClient ragStreamingWebClient() {
            return WebClient.builder().baseUrl("http://localhost:8081").build();
        }
    }
}