package com.clinica.rag;

import java.util.UUID;
import java.util.regex.Pattern;

import org.jboss.logging.MDC;
import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.container.PreMatching;
import jakarta.ws.rs.ext.Provider;

@Provider
@PreMatching
@Priority(Priorities.AUTHENTICATION - 1)
public class CorrelationIdFilter implements ContainerRequestFilter, ContainerResponseFilter {

    public static final String HEADER = "X-Correlation-ID";
    public static final String MDC_KEY = "correlationId";
    private static final String REQUEST_PROPERTY = CorrelationIdFilter.class.getName() + ".id";
    private static final String PREVIOUS_MDC_PROPERTY = CorrelationIdFilter.class.getName() + ".previous";
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    @Override
    public void filter(ContainerRequestContext requestContext) {
        Object previous = MDC.get(MDC_KEY);
        requestContext.setProperty(PREVIOUS_MDC_PROPERTY, previous);
        String correlationId = requestContext.getHeaderString(HEADER);
        if (correlationId == null || !VALID_ID.matcher(correlationId).matches()) {
            correlationId = UUID.randomUUID().toString();
        }
        requestContext.setProperty(REQUEST_PROPERTY, correlationId);
        MDC.put(MDC_KEY, correlationId);
    }

    @Override
    public void filter(ContainerRequestContext requestContext, ContainerResponseContext responseContext) {
        Object correlationId = requestContext.getProperty(REQUEST_PROPERTY);
        if (correlationId instanceof String id) {
            responseContext.getHeaders().putSingle(HEADER, id);
        }
        Object previous = requestContext.getProperty(PREVIOUS_MDC_PROPERTY);
        if (previous instanceof String previousId) {
            MDC.put(MDC_KEY, previousId);
        } else {
            MDC.remove(MDC_KEY);
        }
    }
}