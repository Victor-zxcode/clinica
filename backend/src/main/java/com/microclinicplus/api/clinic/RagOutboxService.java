package com.microclinicplus.api.clinic;

import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RagOutboxService {

    private final RagOutboxRepository repository;
    private final ObjectMapper objectMapper;
    private final MedicalDataCipher cipher;

    public RagOutboxService(
            RagOutboxRepository repository,
            ObjectMapper objectMapper,
            MedicalDataCipher cipher) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.cipher = cipher;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(long recordId, RagIndexRequest request) {
        try {
            String payload = objectMapper.writeValueAsString(request);
            repository.enqueue(UUID.randomUUID(), "PRONTUARIO", Long.toString(recordId), cipher.encrypt(payload));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Não foi possível serializar o evento de indexação do prontuário.",
                    exception);
        }
    }
}