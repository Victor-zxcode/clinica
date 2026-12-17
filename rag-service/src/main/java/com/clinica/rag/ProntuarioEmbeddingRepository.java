package com.clinica.rag;

import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.UUID;

import javax.sql.DataSource;

import dev.langchain4j.data.embedding.Embedding;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

@ApplicationScoped
public class ProntuarioEmbeddingRepository {

    private static final int VECTOR_DIMENSION = 768;
    static final String CANDIDATE_QUERY = """
            WITH nearest_candidates AS MATERIALIZED (
                SELECT embedding.prontuario_id, embedding.chunk_index,
                       embedding.embedding <=> ?::vector AS cosine_distance
                FROM tb_prontuario_embeddings AS embedding
                WHERE embedding.prontuario_id = ANY (?)
                  AND 1 - (embedding.embedding <=> ?::vector) >= ?
                ORDER BY embedding.embedding <=> ?::vector
                LIMIT ?
            )
            SELECT prontuario_id, chunk_index
            FROM nearest_candidates
            ORDER BY cosine_distance, prontuario_id, chunk_index
            """;
    private final DataSource dataSource;

    @Inject
    public ProntuarioEmbeddingRepository(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Transactional
    public void replace(long prontuarioId, List<Embedding> embeddings) {
        List<String> vectors = embeddings.stream().map(this::vectorLiteral).toList();
        try (Connection connection = dataSource.getConnection()) {
            lockProntuario(connection, prontuarioId);
            try (PreparedStatement delete = connection.prepareStatement(
                    "DELETE FROM tb_prontuario_embeddings WHERE prontuario_id = ?")) {
                delete.setLong(1, prontuarioId);
                delete.executeUpdate();
            }
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT INTO tb_prontuario_embeddings (embedding_id, embedding, prontuario_id, chunk_index)
                    VALUES (?, ?::vector, ?, ?)
                    """)) {
                for (int chunkIndex = 0; chunkIndex < vectors.size(); chunkIndex++) {
                    insert.setObject(1, UUID.randomUUID());
                    insert.setString(2, vectors.get(chunkIndex));
                    insert.setLong(3, prontuarioId);
                    insert.setInt(4, chunkIndex);
                    insert.addBatch();
                }
                if (!vectors.isEmpty()) {
                    insert.executeBatch();
                }
            }
        } catch (SQLException exception) {
            throw new IllegalStateException(
                    "Não foi possível substituir os embeddings do prontuário " + prontuarioId + ".", exception);
        }
    }

    @Transactional
    public List<RagContracts.ChunkKey> searchCandidates(
            List<Long> prontuarioIds, Embedding queryEmbedding, int maxResults, double minScore) {
        if (prontuarioIds == null || prontuarioIds.isEmpty()) {
            return List.of();
        }
        String queryVector = vectorLiteral(queryEmbedding);
        try (Connection connection = dataSource.getConnection()) {
            Array ids = connection.createArrayOf("int8", prontuarioIds.toArray(Long[]::new));
            try {
                try (Statement settings = connection.createStatement()) {
                    settings.execute("SET LOCAL hnsw.ef_search = 100");
                    settings.execute("SET LOCAL hnsw.iterative_scan = relaxed_order");
                }
                try (PreparedStatement statement = connection.prepareStatement(CANDIDATE_QUERY)) {
                    statement.setString(1, queryVector);
                    statement.setArray(2, ids);
                    statement.setString(3, queryVector);
                    statement.setDouble(4, minScore);
                    statement.setString(5, queryVector);
                    statement.setInt(6, maxResults);
                    try (ResultSet result = statement.executeQuery()) {
                        List<RagContracts.ChunkKey> candidates = new ArrayList<>();
                        while (result.next()) {
                            candidates.add(new RagContracts.ChunkKey(result.getLong(1), result.getInt(2)));
                        }
                        return List.copyOf(candidates);
                    }
                }
            } finally {
                ids.free();
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Não foi possível buscar candidatos vetoriais.", exception);
        }
    }

    private void lockProntuario(Connection connection, long prontuarioId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
            statement.setLong(1, prontuarioId);
            statement.execute();
        }
    }

    private String vectorLiteral(Embedding embedding) {
        float[] vector = embedding.vector();
        if (vector.length != VECTOR_DIMENSION) {
            throw new IllegalArgumentException(
                    "O embedding deve possuir " + VECTOR_DIMENSION + " dimensões.");
        }
        StringJoiner values = new StringJoiner(",", "[", "]");
        for (float value : vector) {
            values.add(Float.toString(value));
        }
        return values.toString();
    }
}