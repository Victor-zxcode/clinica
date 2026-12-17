package com.clinica.rag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Array;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.LongStream;

import javax.sql.DataSource;

import org.eclipse.microprofile.config.ConfigProvider;
import org.junit.jupiter.api.Test;

import dev.langchain4j.data.embedding.Embedding;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;

@QuarkusTest
@QuarkusTestResource(value = PgVectorIterativeScanTestResource.class, restrictToAnnotatedClass = true)
class PgVectorIterativeScanIntegrationTest {

    private static final int VECTOR_COUNT = 50_000;
    private static final int NEAR_GENERIC_VECTOR_COUNT = 150;
    private static final int AUTHORIZED_CHUNKS_PER_RECORD = 25;
    private static final long GENERIC_PRONTUARIO_ID = 1;
    private static final double MIN_SCORE = 0.70;
    private static final int RESULT_LIMIT = 5;
    private static final List<Long> AUTHORIZED_IDS = LongStream.range(900_001, 901_001).boxed().toList();
    private static final int GENERIC_VECTOR_COUNT =
            VECTOR_COUNT - AUTHORIZED_IDS.size() * AUTHORIZED_CHUNKS_PER_RECORD;

    @Inject
    ProntuarioEmbeddingRepository repository;

    @Inject
    DataSource dataSource;

    @Test
    void restrictedRoleUsesHnswIterativeScanForExactFilteredRecallAndWarmLatency() throws Exception {
        seedRepresentativeDataset();
        Embedding query = queryVector();
        assertRestrictedRoleBoundary();

        List<RagContracts.ChunkKey> exactGroundTruth = exactGroundTruth(query);
        assertEquals(RESULT_LIMIT, exactGroundTruth.size());
        String plan = explainCandidateQuery(query);
        assertTrue(plan.contains("idx_prontuario_embeddings_vector"), plan);

        int backendPidBefore = pooledBackendPid();
        List<RagContracts.ChunkKey> candidates = repository.searchCandidates(
                AUTHORIZED_IDS, query, RESULT_LIMIT, MIN_SCORE);
        assertEquals(exactGroundTruth, candidates);
        assertTrue(candidates.stream().allMatch(candidate -> AUTHORIZED_IDS.contains(candidate.prontuarioId())));
        assertPooledConnectionReset(backendPidBefore);

        for (int warmup = 0; warmup < 3; warmup++) {
            assertEquals(exactGroundTruth,
                    repository.searchCandidates(AUTHORIZED_IDS, query, RESULT_LIMIT, MIN_SCORE));
        }
        List<Long> elapsedMillis = new ArrayList<>();
        for (int sample = 0; sample < 7; sample++) {
            long startNanos = System.nanoTime();
            List<RagContracts.ChunkKey> repeatedCandidates =
                    repository.searchCandidates(AUTHORIZED_IDS, query, RESULT_LIMIT, MIN_SCORE);
            elapsedMillis.add((System.nanoTime() - startNanos) / 1_000_000);
            assertEquals(exactGroundTruth, repeatedCandidates);
        }
        List<Long> sortedTimings = new ArrayList<>(elapsedMillis);
        Collections.sort(sortedTimings);
        long medianMillis = sortedTimings.get(sortedTimings.size() / 2);
        assertTrue(medianMillis < 50,
                "Median warmed filtered-search latency was " + medianMillis + " ms; samples=" + elapsedMillis);
        System.out.println("50k-vector warmed filtered-search latency, ms: " + elapsedMillis);
    }

    private void seedRepresentativeDataset() throws SQLException {
        try (Connection connection = adminConnection()) {
            try (PreparedStatement records = connection.prepareStatement(
                    "INSERT INTO tb_prontuarios (id, paciente_id, consulta_id) VALUES (?, 42, ?)");
                    PreparedStatement embeddings = connection.prepareStatement("""
                            INSERT INTO tb_prontuario_embeddings
                                (embedding_id, embedding, prontuario_id, chunk_index)
                            VALUES (?, ?::vector, ?, ?)
                            """)) {
                insertRecord(records, GENERIC_PRONTUARIO_ID);
                for (long prontuarioId : AUTHORIZED_IDS) {
                    insertRecord(records, prontuarioId);
                }

                int batchSize = 0;
                for (int index = 0; index < GENERIC_VECTOR_COUNT; index++) {
                    double angle = index < NEAR_GENERIC_VECTOR_COUNT
                            ? 0.0001 + index * 0.0003
                            : 1.2 + ((index * 0.6180339887498949) % 1.8);
                    addVector(embeddings, GENERIC_PRONTUARIO_ID, index,
                            vectorLiteral((float) Math.cos(angle), (float) Math.sin(angle)));
                    if (++batchSize == 500) {
                        embeddings.executeBatch();
                        batchSize = 0;
                    }
                }

                for (int recordIndex = 0; recordIndex < AUTHORIZED_IDS.size(); recordIndex++) {
                    for (int chunkIndex = 0; chunkIndex < AUTHORIZED_CHUNKS_PER_RECORD; chunkIndex++) {
                        double angle = 0.12
                                + (recordIndex * AUTHORIZED_CHUNKS_PER_RECORD + chunkIndex) * 0.00002;
                        addVector(embeddings, AUTHORIZED_IDS.get(recordIndex), chunkIndex,
                                vectorLiteral((float) Math.cos(angle), (float) Math.sin(angle)));
                        if (++batchSize == 500) {
                            embeddings.executeBatch();
                            batchSize = 0;
                        }
                    }
                }
                if (batchSize > 0) {
                    embeddings.executeBatch();
                }
            }
            try (Statement statement = connection.createStatement()) {
                statement.execute("""
                        CREATE INDEX idx_prontuario_embeddings_vector
                        ON tb_prontuario_embeddings USING hnsw (embedding vector_cosine_ops)
                        """);
                statement.execute("ANALYZE tb_prontuario_embeddings");
            }
        }
    }

    private void assertRestrictedRoleBoundary() throws SQLException {
        try (Connection admin = adminConnection();
                PreparedStatement statement = admin.prepareStatement("""
                        SELECT has_table_privilege(?, 'tb_prontuario_embeddings', 'SELECT'),
                               has_table_privilege(?, 'tb_prontuarios', 'SELECT')
                        """)) {
            statement.setString(1, PgVectorIterativeScanTestResource.RAG_USERNAME);
            statement.setString(2, PgVectorIterativeScanTestResource.RAG_USERNAME);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                assertTrue(result.getBoolean(1));
                assertFalse(result.getBoolean(2));
            }
        }
        try (Connection restricted = restrictedConnection();
                Statement statement = restricted.createStatement()) {
            assertEquals(PgVectorIterativeScanTestResource.RAG_USERNAME,
                    restricted.getMetaData().getUserName());
            SQLException denied = assertThrows(SQLException.class,
                    () -> statement.executeQuery("SELECT id FROM tb_prontuarios LIMIT 1"));
            assertEquals("42501", denied.getSQLState());
        }
    }

    private List<RagContracts.ChunkKey> exactGroundTruth(Embedding query) throws SQLException {
        try (Connection connection = restrictedConnection()) {
            connection.setAutoCommit(false);
            try (Statement setting = connection.createStatement()) {
                setting.execute("SET LOCAL enable_indexscan = off");
            }
            Array ids = connection.createArrayOf("int8", AUTHORIZED_IDS.toArray(Long[]::new));
            try {
                try (PreparedStatement statement = connection.prepareStatement("""
                        SELECT prontuario_id, chunk_index
                        FROM tb_prontuario_embeddings
                        WHERE prontuario_id = ANY (?)
                          AND 1 - (embedding <=> ?::vector) >= ?
                        ORDER BY embedding <=> ?::vector, prontuario_id, chunk_index
                        LIMIT ?
                        """)) {
                    statement.setArray(1, ids);
                    statement.setString(2, vectorLiteral(query));
                    statement.setDouble(3, MIN_SCORE);
                    statement.setString(4, vectorLiteral(query));
                    statement.setInt(5, RESULT_LIMIT);
                    try (ResultSet result = statement.executeQuery()) {
                        List<RagContracts.ChunkKey> keys = new ArrayList<>();
                        while (result.next()) {
                            keys.add(new RagContracts.ChunkKey(result.getLong(1), result.getInt(2)));
                        }
                        return List.copyOf(keys);
                    }
                }
            } finally {
                ids.free();
                connection.rollback();
            }
        }
    }

    private String explainCandidateQuery(Embedding query) throws SQLException {
        try (Connection connection = restrictedConnection()) {
            connection.setAutoCommit(false);
            try (Statement settings = connection.createStatement()) {
                settings.execute("SET LOCAL hnsw.ef_search = 100");
                settings.execute("SET LOCAL hnsw.iterative_scan = relaxed_order");
            }
            Array ids = connection.createArrayOf("int8", AUTHORIZED_IDS.toArray(Long[]::new));
            try {
                try (PreparedStatement statement = connection.prepareStatement(
                        "EXPLAIN (FORMAT JSON) " + ProntuarioEmbeddingRepository.CANDIDATE_QUERY)) {
                    statement.setString(1, vectorLiteral(query));
                    statement.setArray(2, ids);
                    statement.setString(3, vectorLiteral(query));
                    statement.setDouble(4, MIN_SCORE);
                    statement.setString(5, vectorLiteral(query));
                    statement.setInt(6, RESULT_LIMIT);
                    try (ResultSet result = statement.executeQuery()) {
                        result.next();
                        return result.getString(1);
                    }
                }
            } finally {
                ids.free();
                connection.rollback();
            }
        }
    }

    private void assertPooledConnectionReset(int expectedBackendPid) throws SQLException {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("""
                        SELECT pg_backend_pid(), current_setting('hnsw.ef_search'),
                               current_setting('hnsw.iterative_scan')
                        """)) {
            result.next();
            assertEquals(expectedBackendPid, result.getInt(1), "Expected the single pooled connection to be reused");
            assertEquals("40", result.getString(2));
            assertEquals("off", result.getString(3));
        }
    }

    private int pooledBackendPid() throws SQLException {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("SELECT pg_backend_pid()")) {
            result.next();
            return result.getInt(1);
        }
    }

    private Connection restrictedConnection() throws SQLException {
        return DriverManager.getConnection(adminJdbcUrl(),
                PgVectorIterativeScanTestResource.RAG_USERNAME,
                PgVectorIterativeScanTestResource.RAG_PASSWORD);
    }

    private Connection adminConnection() throws SQLException {
        return DriverManager.getConnection(adminJdbcUrl(),
                ConfigProvider.getConfig().getValue("test.iterative.admin.username", String.class),
                ConfigProvider.getConfig().getValue("test.iterative.admin.password", String.class));
    }

    private String adminJdbcUrl() {
        return ConfigProvider.getConfig().getValue("test.iterative.admin.jdbc-url", String.class);
    }

    private static void insertRecord(PreparedStatement statement, long prontuarioId) throws SQLException {
        statement.setLong(1, prontuarioId);
        statement.setLong(2, prontuarioId);
        statement.executeUpdate();
    }

    private static void addVector(
            PreparedStatement statement, long prontuarioId, int chunkIndex, String vector) throws SQLException {
        statement.setObject(1, UUID.randomUUID());
        statement.setString(2, vector);
        statement.setLong(3, prontuarioId);
        statement.setInt(4, chunkIndex);
        statement.addBatch();
    }

    private static Embedding queryVector() {
        float[] values = new float[768];
        values[0] = 1.0f;
        return Embedding.from(values);
    }

    private static String vectorLiteral(Embedding embedding) {
        float[] values = embedding.vector();
        return vectorLiteral(values[0], values[1]);
    }

    private static String vectorLiteral(float first, float second) {
        StringBuilder vector = new StringBuilder(1_600).append('[')
                .append(first).append(',').append(second);
        for (int index = 2; index < 768; index++) {
            vector.append(",0");
        }
        return vector.append(']').toString();
    }
}