package com.clinica.rag;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

public class PgVectorIterativeScanTestResource implements QuarkusTestResourceLifecycleManager {

    static final String RAG_USERNAME = "rag_service_user";
    static final String RAG_PASSWORD = "rag-test-password";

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
            statement.execute("CREATE EXTENSION IF NOT EXISTS vector");
            statement.execute("CREATE ROLE rag_service_user LOGIN PASSWORD 'rag-test-password'");
            statement.execute("GRANT USAGE ON SCHEMA public TO rag_service_user");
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
            statement.execute("REVOKE ALL ON ALL TABLES IN SCHEMA public FROM rag_service_user");
            statement.execute("REVOKE ALL ON tb_prontuarios FROM rag_service_user");
            statement.execute("""
                    GRANT SELECT, INSERT, UPDATE, DELETE
                    ON tb_prontuario_embeddings TO rag_service_user
                    """);
        } catch (Exception exception) {
            database.stop();
            throw new IllegalStateException("Não foi possível preparar o PostgreSQL de teste restrito.", exception);
        }
        return Map.of(
                "quarkus.datasource.jdbc.url", database.getJdbcUrl(),
                "quarkus.datasource.username", RAG_USERNAME,
                "quarkus.datasource.password", RAG_PASSWORD,
                "quarkus.datasource.jdbc.max-size", "1",
                "test.iterative.admin.jdbc-url", database.getJdbcUrl(),
                "test.iterative.admin.username", database.getUsername(),
                "test.iterative.admin.password", database.getPassword(),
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