package com.clinica.rag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;

@QuarkusTest
@QuarkusTestResource(value = PgVectorTestResource.class, restrictToAnnotatedClass = true)
class HistoricoPacienteIndexerAtomicityTest {

    private static final long CONSULTA_ID = 9991L;
    private static final long CONCURRENT_CONSULTA_ID = 9992L;
    private static final long PACIENTE_ID = 999L;

    @Inject
    DataSource dataSource;

    @Inject
    HistoricoPacienteIndexer indexer;

    @Test
    void preservesExistingEmbeddingsWhenDatabaseWriteFailsDuringReplacement() throws Exception {
        indexer.indexar(request(CONSULTA_ID, "Conteúdo anterior que deve continuar disponível."));
        List<String> previousChunks = chunksForConsultation();
        assertEquals(1, previousChunks.size());

        createFailingInsertTrigger();
        try {
            assertThrows(RuntimeException.class, () -> indexer.indexar(request(CONSULTA_ID,
                    "a".repeat(1400) + " Conteúdo que força a criação do segundo chunk.")));
        } finally {
            dropFailingInsertTrigger();
        }

        assertEquals(previousChunks, chunksForConsultation());
    }

    @Test
    void serializesConcurrentRetriesAndKeepsReindexingIdempotent() throws Exception {
        RagContracts.IndexRequest initialRequest = request(
                CONCURRENT_CONSULTA_ID, "Conteúdo inicial da consulta concorrente.");
        indexer.indexar(initialRequest);
        List<String> previousChunks = chunksForConsultation(CONCURRENT_CONSULTA_ID);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (Connection lockConnection = dataSource.getConnection()) {
            lockConnection.setAutoCommit(false);
            try (PreparedStatement statement = lockConnection.prepareStatement(
                    "SELECT pg_advisory_xact_lock(?)")) {
                statement.setLong(1, CONCURRENT_CONSULTA_ID);
                statement.execute();
            }

            CountDownLatch started = new CountDownLatch(1);
            RagContracts.IndexRequest replacement = request(
                    CONCURRENT_CONSULTA_ID, "Conteúdo atualizado após aguardar o lock.");
            Future<?> reindex = executor.submit(() -> {
                started.countDown();
                indexer.indexar(replacement);
            });

            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                assertTrue(awaitWaitingAdvisoryLock(), "A reindexação concorrente não aguardou o lock transacional.");
                assertEquals(previousChunks, chunksForConsultation(CONCURRENT_CONSULTA_ID));
            } finally {
                lockConnection.commit();
            }

            reindex.get(10, TimeUnit.SECONDS);
            List<String> updatedChunks = chunksForConsultation(CONCURRENT_CONSULTA_ID);
            assertEquals(1, updatedChunks.size());

            indexer.indexar(replacement);
            assertEquals(updatedChunks, chunksForConsultation(CONCURRENT_CONSULTA_ID));
        } finally {
            executor.shutdownNow();
        }
    }

    private void createFailingInsertTrigger() throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE OR REPLACE FUNCTION fail_embedding_write_for_test() RETURNS trigger
                    LANGUAGE plpgsql AS $$
                    BEGIN
                        IF NEW.prontuario_id = 9991 AND NEW.chunk_index = 1 THEN
                            RAISE EXCEPTION 'simulated embedding write failure';
                        END IF;
                        RETURN NEW;
                    END;
                    $$
                    """);
            statement.execute("""
                    CREATE TRIGGER fail_embedding_write_for_test
                    BEFORE INSERT ON tb_prontuario_embeddings
                    FOR EACH ROW EXECUTE FUNCTION fail_embedding_write_for_test()
                    """);
        }
    }

    private void dropFailingInsertTrigger() throws Exception {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("DROP TRIGGER IF EXISTS fail_embedding_write_for_test ON tb_prontuario_embeddings");
            statement.execute("DROP FUNCTION IF EXISTS fail_embedding_write_for_test()");
        }
    }

    private List<String> chunksForConsultation() throws Exception {
        return chunksForConsultation(CONSULTA_ID);
    }

    private List<String> chunksForConsultation(long prontuarioId) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        SELECT chunk_index || ':' || embedding::text FROM tb_prontuario_embeddings
                        WHERE prontuario_id = ? ORDER BY chunk_index
                        """)) {
            statement.setLong(1, prontuarioId);
            try (ResultSet result = statement.executeQuery()) {
                List<String> chunks = new ArrayList<>();
                while (result.next()) {
                    chunks.add(result.getString(1));
                }
                return chunks;
            }
        }
    }

    private boolean awaitWaitingAdvisoryLock() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            try (Connection connection = dataSource.getConnection();
                    Statement statement = connection.createStatement();
                    ResultSet result = statement.executeQuery("""
                            SELECT EXISTS (
                                SELECT 1 FROM pg_locks
                                WHERE locktype = 'advisory' AND NOT granted
                            )
                            """)) {
                if (result.next() && result.getBoolean(1)) {
                    return true;
                }
            }
            Thread.sleep(25);
        }
        return false;
    }

    private static RagContracts.IndexRequest request(long consultaId, String anamnese) {
        return new RagContracts.IndexRequest(
                consultaId,
                PACIENTE_ID,
                consultaId,
                LocalDate.of(2026, 12, 10),
                "Dra. Teste",
                "Acompanhamento",
                anamnese,
                null,
                "R51",
                "Manter observação.",
                List.of(),
                List.of(),
                List.of());
    }
}