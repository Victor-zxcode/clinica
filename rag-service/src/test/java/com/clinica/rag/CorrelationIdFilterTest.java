package com.clinica.rag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.jboss.logging.MDC;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;

class CorrelationIdFilterTest {

    @AfterEach
    void clearMdc() {
        MDC.remove(CorrelationIdFilter.MDC_KEY);
    }

    @Test
    void propagatesValidIdThroughMdcAndResponseHeader() {
        ContainerRequestContext request = mock(ContainerRequestContext.class);
        ContainerResponseContext response = mock(ContainerResponseContext.class);
        MultivaluedMap<String, Object> headers = new MultivaluedHashMap<>();
        Map<String, Object> properties = new HashMap<>();
        when(request.getHeaderString(CorrelationIdFilter.HEADER)).thenReturn("request-id-123");
        when(request.getProperty(anyString())).thenAnswer(invocation -> properties.get(invocation.getArgument(0)));
        doAnswer(invocation -> {
            properties.put(invocation.getArgument(0), invocation.getArgument(1));
            return null;
        }).when(request).setProperty(anyString(), any());
        when(response.getHeaders()).thenReturn(headers);

        CorrelationIdFilter filter = new CorrelationIdFilter();
        filter.filter(request);
        assertEquals("request-id-123", MDC.get(CorrelationIdFilter.MDC_KEY));
        filter.filter(request, response);

        assertEquals("request-id-123", headers.getFirst(CorrelationIdFilter.HEADER));
        assertEquals(null, MDC.get(CorrelationIdFilter.MDC_KEY));
    }

    @Test
    void generatesSafeIdWhenInboundValueIsInvalid() {
        ContainerRequestContext request = mock(ContainerRequestContext.class);
        Map<String, Object> properties = new HashMap<>();
        when(request.getHeaderString(CorrelationIdFilter.HEADER)).thenReturn("invalid id\r\nforged");
        when(request.getProperty(anyString())).thenAnswer(invocation -> properties.get(invocation.getArgument(0)));
        doAnswer(invocation -> {
            properties.put(invocation.getArgument(0), invocation.getArgument(1));
            return null;
        }).when(request).setProperty(anyString(), any());

        new CorrelationIdFilter().filter(request);

        Object correlationId = properties.get(CorrelationIdFilter.class.getName() + ".id");
        assertNotNull(correlationId);
        assertEquals(correlationId, UUID.fromString(correlationId.toString()).toString());
    }
}