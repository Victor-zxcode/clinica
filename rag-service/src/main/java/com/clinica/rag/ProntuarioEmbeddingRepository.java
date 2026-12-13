package com.clinica.rag;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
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

    public List<RagContracts.ChunkKey> searchCandidates(
            long pacienteId, Embedding queryEmbedding, int maxResults, double minScore) {
        String queryVector = vectorLiteral(queryEmbedding);
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        SELECT embedding.prontuario_id, embedding.chunk_index
                        FROM tb_prontuario_embeddings AS embedding
                        JOIN tb_prontuarios AS prontuario ON prontuario.id = embedding.prontuario_id
                        WHERE prontuario.paciente_id = ?
                          AND 1 - (embedding.embedding <=> ?::vector) >= ?
                        ORDER BY embedding.embedding <=> ?::vector,
                                 embedding.prontuario_id, embedding.chunk_index
                        LIMIT ?
                        """)) {
            statement.setLong(1, pacienteId);
            statement.setString(2, queryVector);
            statement.setDouble(3, minScore);
            statement.setString(4, queryVector);
            statement.setInt(5, maxResults);
            try (ResultSet result = statement.executeQuery()) {
                List<RagContracts.ChunkKey> candidates = new ArrayList<>();
                while (result.next()) {
                    candidates.add(new RagContracts.ChunkKey(result.getLong(1), result.getInt(2)));
                }
                return List.copyOf(candidates);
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