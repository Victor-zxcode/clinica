package com.microclinicplus.api.clinic;

public final class RagServiceUnavailableException extends RuntimeException {

    public RagServiceUnavailableException() {
        super("RAG request failed");
    }
}