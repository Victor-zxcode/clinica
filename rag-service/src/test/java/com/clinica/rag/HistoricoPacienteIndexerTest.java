package com.clinica.rag;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.store.embedding.filter.Filter;
import io.quarkiverse.langchain4j.pgvector.PgVectorEmbeddingStore;

class HistoricoPacienteIndexerTest {

    @Test
    void preservesExistingEmbeddingsWhenEmbeddingGenerationFails() {
        PgVectorEmbeddingStore store = mock(PgVectorEmbeddingStore.class);
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        when(embeddingModel.embedAll(anyList())).thenThrow(new RuntimeException("Ollama unavailable"));

        HistoricoPacienteIndexer indexer = new HistoricoPacienteIndexer(store, embeddingModel);

        assertThrows(RuntimeException.class, () -> indexer.indexar(sampleRequest()));
        verify(store, never()).removeAll(any(Filter.class));
        verify(store, never()).addAll(anyList(), anyList());
    }

    @Test
    void replacesConsultationEmbeddingsAfterGeneratingNewVectors() {
        PgVectorEmbeddingStore store = mock(PgVectorEmbeddingStore.class);
        EmbeddingModel embeddingModel = mock(EmbeddingModel.class);
        when(embeddingModel.embedAll(anyList()))
                .thenReturn(Response.from(List.of(Embedding.from(new float[768]))));

        HistoricoPacienteIndexer indexer = new HistoricoPacienteIndexer(store, embeddingModel);
        indexer.indexar(sampleRequest());

        verify(store).removeAll(any(Filter.class));
        verify(store).addAll(anyList(), anyList());
    }

    private static RagContracts.IndexRequest sampleRequest() {
        return new RagContracts.IndexRequest(
                12L,
                99L,
                LocalDate.of(2026, 12, 10),
                "Dra. Teste",
                "Cefaleia",
                "Dor frontal há dois dias.",
                "Sem sinais meníngeos.",
                "R51",
                "Analgesia e hidratação.",
                List.of(),
                List.of(),
                List.of());
    }
}
