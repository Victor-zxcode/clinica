package com.microclinicplus.api.clinic;

import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;

@Service
public class RagServiceResilience {

    static final String UNAVAILABLE_MESSAGE =
            "O assistente de prontuários está temporariamente indisponível. Tente novamente em alguns instantes.";
    private static final Logger logger = LoggerFactory.getLogger(RagServiceResilience.class);

    @CircuitBreaker(name = "ragService", fallbackMethod = "fallback")
    @Retry(name = "ragService")
    public <T> T execute(String operation, Supplier<T> request) {
        return request.get();
    }

    public <T> T fallback(String operation, Supplier<T> request, Throwable failure) {
        logger.warn("Serviço RAG temporariamente indisponível (operação={}, correlationId={}).",
                operation, MDC.get(CorrelationIdInterceptor.MDC_KEY));
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE_MESSAGE);
    }
}