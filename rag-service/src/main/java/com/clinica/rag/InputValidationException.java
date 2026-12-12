package com.clinica.rag;

import jakarta.ws.rs.BadRequestException;

public class InputValidationException extends BadRequestException {

    public InputValidationException(String message) {
        super(message);
    }
}