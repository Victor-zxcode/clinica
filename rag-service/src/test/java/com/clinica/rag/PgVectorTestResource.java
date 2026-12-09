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
                DockerImageName.parse("ghcr.io/serverpod/postgres:16").asCompatibleSubstituteFor("postgres"));
        database.start();
        try (Connection connection = DriverManager.getConnection(
                database.getJdbcUrl(), database.getUsername(), database.getPassword());
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION IF NOT EXISTS vector");
            statement.execute("CREATE TABLE tb_pacientes (id BIGINT PRIMARY KEY)");
            statement.execute("CREATE TABLE tb_consultas (id BIGINT PRIMARY KEY)");
            statement.execute("INSERT INTO tb_pacientes (id) VALUES (42)");
            statement.execute("INSERT INTO tb_consultas (id) VALUES (99)");
        } catch (Exception exception) {
            database.stop();
            throw new IllegalStateException("Não foi possível preparar o PostgreSQL de teste.", exception);
        }
        return Map.of(
                "quarkus.datasource.jdbc.url", database.getJdbcUrl(),
                "quarkus.datasource.username", database.getUsername(),
                "quarkus.datasource.password", database.getPassword(),
                "app.rag.internal-token", "test-internal-token");
    }

    @Override
    public void stop() {
        if (database != null) {
            database.stop();
        }
    }
}