package com.clinica.rag;

import static dev.langchain4j.data.document.splitter.DocumentSplitters.recursive;
import static dev.langchain4j.store.embedding.filter.MetadataFilterBuilder.metadataKey;

import java.util.ArrayList;
import java.util.List;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import io.quarkiverse.langchain4j.pgvector.PgVectorEmbeddingStore;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

@ApplicationScoped
public class HistoricoPacienteIndexer {

    private final PgVectorEmbeddingStore store;
    private final EmbeddingModel embeddingModel;

    @Inject
    public HistoricoPacienteIndexer(PgVectorEmbeddingStore store, EmbeddingModel embeddingModel) {
        this.store = store;
        this.embeddingModel = embeddingModel;
    }

    public void indexar(RagContracts.IndexRequest request) {
        Metadata metadata = new Metadata();
        metadata.put("paciente_id", request.pacienteId());
        metadata.put("consulta_id", request.consultaId());
        metadata.put("data_consulta", request.dataConsulta().toString());
        metadata.put("medico_nome", request.medicoNome());

        Document document = Document.from(clinicalText(request), metadata);
        List<TextSegment> segments = recursive(1000, 150).split(document);
        List<Embedding> embeddings = segments.isEmpty()
                ? List.of()
                : embeddingModel.embedAll(segments).content();

        replaceConsultationEmbeddings(request.consultaId(), embeddings, segments);
    }

    @Transactional
    void replaceConsultationEmbeddings(
            long consultaId, List<Embedding> embeddings, List<TextSegment> segments) {
        store.removeAll(metadataKey("consulta_id").isEqualTo(consultaId));
        if (!segments.isEmpty()) {
            store.addAll(embeddings, segments);
        }
    }

    private String clinicalText(RagContracts.IndexRequest request) {
        List<String> sections = new ArrayList<>();
        sections.add("Queixa principal: " + request.queixaPrincipal());
        sections.add("Anamnese: " + request.anamnese());
        addSection(sections, "Exame físico", request.exameFisico());
        addSection(sections, "Diagnóstico CID-10", request.diagnosticoCid10());
        sections.add("Conduta médica: " + request.condutaMedica());
        request.prescricoes().forEach(item -> sections.add(
                "Prescrição: " + item.titulo() + ". Instruções: " + nullToEmpty(item.detalhes())));
        request.exames().forEach(item -> sections.add(
                "Exame solicitado: " + item.titulo() + ". Indicação: " + nullToEmpty(item.detalhes())));
        request.adendos().forEach(item -> sections.add("Adendo: " + item.titulo()));
        return String.join("\n", sections);
    }

    private static void addSection(List<String> sections, String name, String content) {
        if (content != null && !content.isBlank()) {
            sections.add(name + ": " + content);
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}