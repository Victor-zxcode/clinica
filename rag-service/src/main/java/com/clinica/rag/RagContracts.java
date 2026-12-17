package com.clinica.rag;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class RagContracts {

    public static final int MAX_AUTHORIZED_RECORD_IDS = 1000;

    private RagContracts() {
    }

    public record SearchRequest(
            @NotBlank @Size(max = 2000) String pergunta,
            @NotNull @Size(max = MAX_AUTHORIZED_RECORD_IDS) List<@NotNull @Positive Long> prontuarioIds) {
    }

    public record CandidateResponse(List<ChunkKey> candidatos) {
    }

    public record ErrorResponse(String message) {
    }

    public record ChunkKey(long prontuarioId, int chunkIndex) {
    }

    public record SynthesisRequest(
            @NotBlank @Size(max = 2000) String pergunta,
            @NotEmpty @Size(max = 4) List<@Valid HydratedChunk> trechos) {
    }

    public record HydratedChunk(@NotBlank @Size(max = 12000) String texto) {
    }

    public record SynthesisResponse(String resposta) {
    }

    public record IndexRequest(
            @NotNull @Positive Long prontuarioId,
            @NotNull @Positive Long pacienteId,
            @NotNull @Positive Long consultaId,
            @NotNull LocalDate dataConsulta,
            @NotBlank @Size(max = 150) String medicoNome,
            @NotBlank @Size(max = 3000) String queixaPrincipal,
            @NotBlank @Size(max = 12000) String anamnese,
            @Size(max = 12000) String exameFisico,
            @Size(max = 10) String diagnosticoCid10,
            @NotBlank @Size(max = 12000) String condutaMedica,
            @NotNull List<@Valid ClinicalItem> prescricoes,
            @NotNull List<@Valid ClinicalItem> exames,
            @NotNull List<@Valid ClinicalItem> adendos) {
    }

    public record ClinicalItem(@NotBlank @Size(max = 300) String titulo, @Size(max = 3000) String detalhes) {
    }
}