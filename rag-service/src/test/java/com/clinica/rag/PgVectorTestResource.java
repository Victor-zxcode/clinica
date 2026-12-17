package com.clinica.rag;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

public class PgVectorTestResource implements QuarkusTestResourceLifecycleManager {

    private PostgreSQLContainer<?> database;

    @Override
    public Map<String, String> start() {
        database = new PostgreSQLContainer<>(
                DockerImageName.parse("clinica-postgres:16-postgis-3.5-pgvector-0.8.0")
                        .asCompatibleSubstituteFor("postgres"));
        database.start();
        try (Connection connection = DriverManager.getConnection(
                database.getJdbcUrl(), database.getUsername(), database.getPassword());
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS postgis");
            statement.execute("CREATE EXTENSION IF NOT EXISTS vector");
            statement.execute("CREATE TABLE tb_pacientes (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE tb_consultas (id BIGINT PRIMARY KEY)");
            statement.execute("""
                    CREATE TABLE tb_prontuarios (
                        id BIGINT PRIMARY KEY,
                        paciente_id BIGINT NOT NULL,
                        consulta_id BIGINT NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE tb_prontuario_embeddings (
                        embedding_id UUID PRIMARY KEY,
                        embedding vector(768) NOT NULL,
                        prontuario_id BIGINT NOT NULL REFERENCES tb_prontuarios(id) ON DELETE CASCADE,
                        chunk_index INTEGER NOT NULL CHECK (chunk_index >= 0),
                        UNIQUE (prontuario_id, chunk_index)
                    )
                    """);
            statement.execute("""
                    CREATE INDEX idx_prontuario_embeddings_vector
                    ON tb_prontuario_embeddings USING hnsw (embedding vector_cosine_ops)
                    """);
            statement.execute("INSERT INTO tb_pacientes (id) VALUES (42), (43), (44), (999)");
            statement.execute("INSERT INTO tb_consultas (id) VALUES (99), (100), (101), (9991), (9992)");
            statement.execute("""
                    INSERT INTO tb_prontuarios (id, paciente_id, consulta_id) VALUES
                    (99, 42, 99), (100, 43, 100), (101, 44, 101),
                    (9991, 999, 9991), (9992, 999, 9992)
                    """);
        } catch (Exception exception) {
            database.stop();
            throw new IllegalStateException("Não foi possível preparar o PostgreSQL de teste.", exception);
        }
        return Map.of(
                "quarkus.datasource.jdbc.url", database.getJdbcUrl(),
                "quarkus.datasource.username", database.getUsername(),
                "quarkus.datasource.password", database.getPassword(),
                "quarkus.langchain4j.ollama.devservices.enabled", "false",
                "app.rag.internal-token", "test-internal-token");
    }

    @Override
    public void stop() {
        if (database != null) {
            database.stop();
        }
    }
}