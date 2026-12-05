package com.microclinicplus.api.patient;

import org.springframework.http.HttpStatus;

public class PatientException extends RuntimeException {

    private final HttpStatus status;

    public PatientException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
