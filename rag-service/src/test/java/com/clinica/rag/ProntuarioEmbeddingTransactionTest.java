package com.clinica.rag;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import dev.langchain4j.data.embedding.Embedding;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;

@QuarkusTest
@QuarkusTestResource(value = PgVectorTestResource.class, restrictToAnnotatedClass = true)
class ProntuarioEmbeddingTransactionTest {

    @Inject
    ProntuarioEmbeddingRepository repository;

    @Inject
    DataSource dataSource;

    @Test
    @TestTransaction
    void appliesIterativeSettingsInTransactionAndReturnsScopedOrderedKeys() throws Exception {
        Embedding query = vector(1.0f, 0.0f);
        repository.replace(99, List.of(query, vector(0.8f, 0.6f), query, vector(0.0f, 1.0f)));
        repository.replace(100, List.of(query));

        List<RagContracts.ChunkKey> candidates = repository.searchCandidates(
                List.of(99L), query, 10, 0.70);

        assertEquals(List.of(
                new RagContracts.ChunkKey(99, 0),
                new RagContracts.ChunkKey(99, 2),
                new RagContracts.ChunkKey(99, 1)), candidates);
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("""
                        SELECT current_setting('hnsw.ef_search'), current_setting('hnsw.iterative_scan')
                        """)) {
            result.next();
            assertEquals("100", result.getString(1));
            assertEquals("relaxed_order", result.getString(2));
        }
    }

    private static Embedding vector(float first, float second) {
        float[] values = new float[768];
        values[0] = first;
        values[1] = second;
        return Embedding.from(values);
    }
}