package com.microclinicplus.api.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void preservesValidCorrelationIdInMdcAndResponseHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationIdFilter.HEADER, "request-correlation-123");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (servletRequest, servletResponse) ->
                assertEquals("request-correlation-123", MDC.get(CorrelationIdFilter.MDC_KEY)));

        assertEquals("request-correlation-123", response.getHeader(CorrelationIdFilter.HEADER));
        assertEquals(null, MDC.get(CorrelationIdFilter.MDC_KEY));
    }

    @Test
    void replacesInvalidCorrelationIdToPreventLogInjection() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationIdFilter.HEADER, "invalid id\r\nforged-log-entry");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (servletRequest, servletResponse) ->
                assertNotNull(MDC.get(CorrelationIdFilter.MDC_KEY)));

        String correlationId = response.getHeader(CorrelationIdFilter.HEADER);
        assertNotNull(correlationId);
        assertNotEquals("invalid id\r\nforged-log-entry", correlationId);
        assertEquals(correlationId, UUID.fromString(correlationId).toString());
    }
}