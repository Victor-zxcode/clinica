package com.microclinicplus.api.clinic;

import static com.microclinicplus.api.clinic.ClinicContracts.ClinicalDocumentResponse;
import static com.microclinicplus.api.clinic.ClinicContracts.ClinicalItemResponse;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public record RagIndexRequest(
        long prontuarioId,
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
                document.id(),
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

    String clinicalText() {
        List<String> sections = new ArrayList<>();
        sections.add("Queixa principal: " + queixaPrincipal);
        sections.add("Anamnese: " + anamnese);
        addSection(sections, "Exame físico", exameFisico);
        addSection(sections, "Diagnóstico CID-10", diagnosticoCid10);
        sections.add("Conduta médica: " + condutaMedica);
        prescricoes.forEach(item -> sections.add(
                "Prescrição: " + item.titulo() + ". Instruções: " + nullToEmpty(item.detalhes())));
        exames.forEach(item -> sections.add(
                "Exame solicitado: " + item.titulo() + ". Indicação: " + nullToEmpty(item.detalhes())));
        adendos.forEach(item -> sections.add("Adendo: " + item.titulo()));
        return String.join("\n", sections);
    }

    RagIndexRequest withProntuarioId(long id) {
        return new RagIndexRequest(
                id,
                pacienteId,
                consultaId,
                dataConsulta,
                medicoNome,
                queixaPrincipal,
                anamnese,
                exameFisico,
                diagnosticoCid10,
                condutaMedica,
                prescricoes,
                exames,
                adendos);
    }

    private static List<RagClinicalItem> items(List<ClinicalItemResponse> items) {
        return items.stream()
                .map(item -> new RagClinicalItem(item.titulo(), item.detalhes()))
                .toList();
    }

    private static void addSection(List<String> sections, String name, String content) {
        if (content != null && !content.isBlank()) {
            sections.add(name + ": " + content);
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    public record RagClinicalItem(String titulo, String detalhes) {
    }
}