package com.clinica.rag;

import java.util.List;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

@Provider
public class InputValidationExceptionMapper implements ExceptionMapper<InputValidationException> {

    @Override
    public Response toResponse(InputValidationException exception) {
        return Response.status(Response.Status.BAD_REQUEST)
                .entity(new RagContracts.SearchResponse(exception.getMessage(), List.of()))
                .build();
    }
}