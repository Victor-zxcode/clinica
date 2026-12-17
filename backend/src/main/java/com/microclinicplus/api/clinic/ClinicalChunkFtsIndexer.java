package com.microclinicplus.api.clinic;

import org.springframework.stereotype.Service;

@Service
public class ClinicalChunkFtsIndexer {

    private final ClinicalChunkFtsRepository repository;

    public ClinicalChunkFtsIndexer(ClinicalChunkFtsRepository repository) {
        this.repository = repository;
    }

    public void index(RagIndexRequest request) {
        repository.replace(
                request.pacienteId(), request.prontuarioId(), ClinicalChunkHydrator.split(request));
    }
}