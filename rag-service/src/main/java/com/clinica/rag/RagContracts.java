package com.clinica.rag;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class RagContracts {

    private RagContracts() {
    }

    public record SearchRequest(@NotBlank @Size(max = 2000) String pergunta) {
    }

    public record SearchResponse(String resposta, List<Source> fontes) {
    }

    public record Source(long consultaId, LocalDate dataConsulta, String medicoNome) {
    }

    public record IndexRequest(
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