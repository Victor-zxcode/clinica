package com.clinica.rag;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;

@Provider
@Priority(Priorities.AUTHENTICATION)
public class RagInternalTokenFilter implements ContainerRequestFilter {

    private static final String HEADER = "X-Internal-Token";
    private static final String UNAUTHORIZED = "Não autorizado.";

    @Inject
    @ConfigProperty(name = "app.rag.internal-token")
    String expectedToken;

    @Override
    public void filter(ContainerRequestContext requestContext) {
        String suppliedToken = requestContext.getHeaderString(HEADER);
        if (expectedToken == null || expectedToken.isBlank() || suppliedToken == null
                || !MessageDigest.isEqual(
                        expectedToken.getBytes(StandardCharsets.UTF_8),
                        suppliedToken.getBytes(StandardCharsets.UTF_8))) {
            requestContext.abortWith(Response.status(Response.Status.UNAUTHORIZED)
                    .entity(UNAUTHORIZED)
                    .build());
        }
    }
}