package com.microclinicplus.api.clinic;

import static com.microclinicplus.api.clinic.ClinicContracts.ClinicalDocumentResponse;
import static com.microclinicplus.api.clinic.ClinicContracts.ClinicalItemResponse;

import java.time.LocalDate;
import java.util.List;

public record RagIndexRequest(
        long pacienteId,
        long consultaId,
        LocalDate dataConsulta,
        String medicoNome,
        String queixaPrincipal,
        String anamnese,
        String exameFisico,
        String diagnosticoCid10,
        String condutaMedica,
        List<RagClinicalItem> prescricoes,
        List<RagClinicalItem> exames,
        List<RagClinicalItem> adendos) {

    static RagIndexRequest from(ClinicalDocumentResponse document) {
        LocalDate finalizationDate = document.finalizadoEm() == null
                ? document.criadoEm().toLocalDate()
                : document.finalizadoEm().toLocalDate();
        return new RagIndexRequest(
                document.pacienteId(),
                document.consultaId(),
                finalizationDate,
                document.medicoNome(),
                document.queixaPrincipal(),
                document.anamnese(),
                document.exameFisico(),
                document.diagnosticoCid10(),
                document.condutaMedica(),
                items(document.prescricoes()),
                items(document.exames()),
                items(document.adendos()));
    }

    private static List<RagClinicalItem> items(List<ClinicalItemResponse> items) {
        return items.stream()
                .map(item -> new RagClinicalItem(item.titulo(), item.detalhes()))
                .toList();
    }

    public record RagClinicalItem(String titulo, String detalhes) {
    }
}